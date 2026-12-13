"""Owner-scoped SQL index of cloud audio with an assigned target ISRC."""
import asyncio
from datetime import datetime,timezone
import hashlib
import json
import logging
from pathlib import Path
import time
import uuid

from app.services.download_cache import key,regular
from app.services.catalogue_metadata import target_isrc
from app.services.storage_safety import STORAGE_LOCK,stage_json
from app.services.download_lifecycle import blocking
from app.services.audio_catalogue import text

log=logging.getLogger(__name__)


def owner_directory(base,owner):
    uuid.UUID(owner)
    root=Path(base)
    directory=root/key(owner)
    if root.is_symlink() or root.is_junction() or directory.is_symlink() or directory.is_junction():
        raise ValueError('Unsafe personal catalogue storage')
    return directory


def notifications(base):
    root=Path(base)/'_personal_audio_catalogue_dirty'
    if root.is_symlink() or root.is_junction():raise ValueError('Unsafe personal notifications')
    return root


def notify_personal(base,owner,identifier):
    import os
    try:
        uuid.UUID(owner)
        with STORAGE_LOCK:
            root=notifications(base);root.mkdir(parents=True,exist_ok=True,mode=0o700)
            path=root/(key(owner+':'+identifier)+'.json')
            os.replace(stage_json(path,dict(user_id=owner,track_id=identifier,revision=uuid.uuid4().hex)),path)
    except (OSError,ValueError,TypeError):
        log.warning('Personal audio catalogue notification deferred')


def verified_personal(base,owner,identifier,*,require_isrc=True):
    root=owner_directory(base,owner)
    metadata_path=root/(key(identifier)+'.json');audio=metadata_path.with_suffix('.audio')
    with STORAGE_LOCK:
        if not regular(metadata_path) or not regular(audio):return None
        try:
            raw=metadata_path.read_bytes();meta=json.loads(raw)
            if not isinstance(meta,dict):return None
            code=target_isrc(meta)
            if meta.get('track_id')!=identifier or (require_isrc and code is None):return None
            before=audio.stat()
            if before.st_size<=0:return None
            with audio.open('rb') as stream:digest=hashlib.file_digest(stream,'sha256').hexdigest()
            after=audio.stat()
            signature=lambda s:(s.st_dev,s.st_ino,s.st_size,s.st_mtime_ns)
            if signature(before)!=signature(after) or metadata_path.read_bytes()!=raw:return None
        except (OSError,ValueError,TypeError):return None
        labels={name:text(meta.get(name)) or None for name in ('title','artist_name','album_title','artist_id','album_id','cover_uri')}
        labels['title']=labels['title'] or 'Sans titre'
        labels['duration_ms']=meta.get('duration_ms') if isinstance(meta.get('duration_ms'),int) else None
        labels['library_visible']=meta.get('library_visible') is not False
        acquired = None
        if meta.get('cache_origin') == 'native_v1' and meta.get('cache_sha256') == digest:
            try:
                date = datetime.fromisoformat(meta.get('cloud_acquired_at') or '')
                if date.tzinfo and date <= datetime.now(timezone.utc):
                    acquired = date.astimezone(timezone.utc).isoformat()
            except (ValueError,TypeError):pass
        return dict(track_id=identifier,isrc=code,audio_sha256=digest,size_bytes=after.st_size,
            verified_at=datetime.now(timezone.utc).isoformat(),cloud_acquired_at=acquired,metadata=labels)


class PersonalAudioCatalogue:
    def __init__(self,base,db):
        self.base,self.db=Path(base),db
        self.stopping=asyncio.Event();self.last_full=None

    def snapshot(self,owner):
        if not self.base.is_dir():raise ValueError('Personal audio storage unavailable')
        root=owner_directory(self.base,owner);rows=[]
        for path in sorted(root.glob('*.json')):
            if not regular(path):continue
            try:meta=json.loads(path.read_text(encoding='utf-8'))
            except json.JSONDecodeError:continue
            if not isinstance(meta,dict):continue
            identifier=meta.get('track_id')
            if not isinstance(identifier,str) or key(identifier)!=path.stem:continue
            row=verified_personal(self.base,owner,identifier,require_isrc=False)
            if row:rows.append(row)
        return rows

    def existing(self,owner=None):
        rows=[]
        for offset in range(0,1000000,1000):
            q=self.db.table('user_audio_catalogue_assets').select('user_id,track_id').order('user_id').order('track_id')
            if owner:q=q.eq('user_id',owner)
            batch=q.range(offset,offset+999).execute().data
            if not isinstance(batch,list):raise ValueError('Incomplete personal SQL inventory')
            rows.extend(batch)
            if len(batch)<1000:return rows
        raise ValueError('Personal SQL inventory exceeds bound')

    def sync(self,owner=None,*,force=False):
        started=datetime.now(timezone.utc).isoformat();events=[]
        root=notifications(self.base)
        for path in sorted(root.glob('*.json'))[:1000]:
            if not regular(path):continue
            raw=path.read_bytes()
            try:
                event=json.loads(raw);uuid.UUID(event['user_id'])
                if key(event['user_id']+':'+event['track_id'])!=path.stem:continue
                if owner is None or event['user_id']==owner:events.append((path,raw,event))
            except (ValueError,KeyError,TypeError):continue
        full=force or self.last_full is None or time.monotonic()-self.last_full>=3600
        known=self.existing(owner) if full else []
        owners=({owner} if owner else {r['user_id']for r in known})|{e['user_id']for _,_,e in events}
        count=0
        for user in sorted(owners):
            if full:
                rows=self.snapshot(user)
                missing=sorted({r['track_id']for r in known if r['user_id']==user}-{r['track_id']for r in rows})
            else:
                rows=[];missing=[]
                for _,_,e in events:
                    if e['user_id']!=user:continue
                    row=verified_personal(self.base,user,e['track_id'],require_isrc=False)
                    if row:rows.append(row)
                    else:missing.append(e['track_id'])
            for index in range(0,max(len(rows),len(missing)),100):
                result=self.db.rpc('aura_sync_personal_audio_catalogue',dict(p_user_id=user,p_rows=rows[index:index+100],
                    p_missing=missing[index:index+100],p_scan_started_at=started)).execute().data
                if not isinstance(result,dict) or not isinstance(result.get('applied'),int):raise ValueError('Unconfirmed personal catalogue write')
            count+=len(rows)
        with STORAGE_LOCK:
            for path,raw,_ in events:
                if path.exists() and path.read_bytes()==raw:path.unlink()
        if full:self.last_full=time.monotonic()
        return dict(owners=len(owners),verified=count,full=full)

    def available(self,owner,user_db,cursor=None,limit=50):
        query=user_db.table('user_audio_catalogue_assets').select('track_id,isrc,audio_sha256').eq('user_id',owner).eq('available',True).not_.is_('isrc','null').order('track_id')
        if cursor:query=query.gt('track_id',cursor)
        rows=query.limit(limit).execute().data
        if not isinstance(rows,list):raise ValueError('Personal catalogue unavailable')
        items=[]
        for row in rows:
            actual=verified_personal(self.base,owner,row['track_id'])
            if actual and actual['audio_sha256']==row['audio_sha256'] and actual['isrc']==row['isrc']:
                items.append(dict(id=row['track_id'],isrc=actual['isrc'],source='personal_cloud',**actual['metadata']))
        return dict(items=items,next_cursor=rows[-1]['track_id'] if rows and len(rows)==limit else None)

    def recent(self,owner,user_db,limit=4):
        query=(user_db.table('user_audio_catalogue_assets')
            .select('track_id,audio_sha256,cloud_acquired_at').eq('user_id',owner).eq('available',True)
            .eq('metadata->>library_visible','true').not_.is_('cloud_acquired_at','null')
            .order('cloud_acquired_at',desc=True).order('track_id'))
        items=[]
        # Bounded pagination skips stale files without scanning the full cloud.
        for offset in range(0,100,20):
            rows=query.range(offset,offset+19).execute().data
            if not isinstance(rows,list):raise ValueError('Recent cloud catalogue unavailable')
            for row in rows:
                actual=verified_personal(self.base,owner,row['track_id'],require_isrc=False)
                if (actual and actual['audio_sha256']==row['audio_sha256']
                    and actual['cloud_acquired_at'] and actual['metadata']['library_visible']
                    and datetime.fromisoformat(actual['cloud_acquired_at'])==datetime.fromisoformat(row['cloud_acquired_at'])):
                    items.append(dict(id=row['track_id'],isrc=actual['isrc'],
                        cloud_acquired_at=actual['cloud_acquired_at'],**actual['metadata']))
                    if len(items)==limit:return dict(items=items)
            if len(rows)<20:break
        return dict(items=items)

    async def run(self):
        while not self.stopping.is_set():
            try:await blocking(self.sync)
            except asyncio.CancelledError:raise
            except Exception:log.warning('Personal audio SQL catalogue reconciliation deferred')
            try:await asyncio.wait_for(self.stopping.wait(),timeout=3)
            except TimeoutError:pass
