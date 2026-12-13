"""Explicit native-audio inventory. Default: verify/preview, never SQL writes."""
import argparse
import json
from app.config import get_settings
from app.services.audio_catalogue import AudioCatalogue


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--apply',action='store_true')
    args = parser.parse_args()
    db = None
    if args.apply:
        from app.db.supabase import supabase
        db = supabase
    service = AudioCatalogue(get_settings().sync_files_dir,db)
    if args.apply:
        print(json.dumps(service.sync(force=True)))
    else:
        rows = service.snapshot()
        print(json.dumps(dict(verified_audio=len(rows),tracks=len({r['track']['id']for r in rows if r['track']}),
            artists=len({a['id']for r in rows for a in r['artists']}),
            albums=len({r['album']['id']for r in rows if r['album']}),unresolved=sum(r['track'] is None for r in rows),writes=False)))


if __name__ == '__main__':
    main()
