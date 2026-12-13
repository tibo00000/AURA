import { useEffect, useState } from "react";
import { createPortal } from "react-dom";
import { Check, Pencil, Search, SlidersHorizontal, Trash2, X } from "lucide-react";
import * as api from "../api/tauriBridge";
import type { CloudTrack, Playlist, UpdateTrackMetadataInput, YtmCandidate } from "../types";
import { formatTrackCount } from "../utils/libraryCatalog";
import { CoverArt } from "./CoverArt";

interface AddToPlaylistModalProps {
  track: CloudTrack | null;
  playlists: Playlist[];
  busy: boolean;
  onAdd: (playlistId: string, track: CloudTrack) => Promise<void>;
  onClose: () => void;
}

export function AddToPlaylistModal({
  track,
  playlists,
  busy,
  onAdd,
  onClose,
}: AddToPlaylistModalProps) {
  const [duplicateTarget, setDuplicateTarget] = useState<Playlist | null>(null);

  useEffect(() => {
    setDuplicateTarget(null);
  }, [track]);

  useEffect(() => {
    if (!track) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "Escape" && !busy) onClose();
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [track, busy, onClose]);

  if (!track) return null;

  return createPortal(
    <div
      className="aura-modal-backdrop"
      role="dialog"
      aria-modal="true"
      aria-labelledby="aura-pl-modal-title"
      onClick={() => {
        if (!busy) onClose();
      }}
    >
      <div className="aura-modal-card" onClick={(e) => e.stopPropagation()}>
        <div className="aura-modal-header">
          <div style={{ minWidth: 0 }}>
            <h2 id="aura-pl-modal-title" className="aura-modal-title">
              Ajouter à une playlist
            </h2>
            <div className="aura-ellipsis" style={{ fontSize: 12, color: "var(--aura-text-secondary)", marginTop: 2 }}>
              {track.title} — {track.artist_name}
            </div>
          </div>
          <button
            type="button"
            className="aura-subtle-icon-btn"
            aria-label="Fermer"
            disabled={busy}
            onClick={onClose}
          >
            <X size={15} />
          </button>
        </div>

        {duplicateTarget ? (
          <div style={{ display: "flex", flexDirection: "column", gap: 14 }}>
            <div className="aura-modal-alert warn">
              « {track.title} » est déjà dans « {duplicateTarget.name} ». L&apos;ajouter quand même ?
            </div>
            <div className="aura-modal-footer">
              <button
                type="button"
                className="aura-pill-btn"
                disabled={busy}
                onClick={() => setDuplicateTarget(null)}
              >
                Annuler
              </button>
              <button
                type="button"
                className="aura-pill-btn accent"
                disabled={busy}
                onClick={() => void onAdd(duplicateTarget.id, track)}
              >
                Ajouter quand même
              </button>
            </div>
          </div>
        ) : playlists.length === 0 ? (
          <div style={{ fontSize: 13, color: "var(--aura-text-secondary)", padding: "12px 0" }}>
            Aucune playlist disponible sur ce compte.
          </div>
        ) : (
          <div className="aura-modal-list aura-scroll">
            {playlists.map((pl) => {
              const alreadyPresent = pl.items.some((item) => item.track_id === track.id);
              return (
                <button
                  key={pl.id}
                  type="button"
                  className="aura-modal-list-row"
                  disabled={busy}
                  onClick={() => {
                    if (alreadyPresent) {
                      setDuplicateTarget(pl);
                    } else {
                      void onAdd(pl.id, track);
                    }
                  }}
                >
                  <CoverArt
                    src={pl.cover_uri}
                    alt={pl.name}
                    seed={pl.id}
                    size={40}
                    radius={4}
                  />
                  <div style={{ minWidth: 0, flex: 1 }}>
                    <div className="aura-ellipsis" style={{ fontSize: 13.5, fontWeight: 600 }}>
                      {pl.name}
                    </div>
                    <div className="aura-tabular" style={{ fontSize: 12, color: "var(--aura-text-secondary)" }}>
                      {formatTrackCount(pl.items.length)}
                    </div>
                  </div>
                  {alreadyPresent && (
                    <span className="aura-unsynced-tag">
                      <Check size={11} style={{ marginRight: 4, verticalAlign: "-1px" }} />
                      Déjà ajoutée
                    </span>
                  )}
                </button>
              );
            })}
          </div>
        )}
      </div>
    </div>,
    document.body,
  );
}

interface EditTrackMetadataModalProps {
  track: CloudTrack | null;
  busy: boolean;
  onSave: (trackId: string, input: UpdateTrackMetadataInput) => Promise<void>;
  onClose: () => void;
}

export function EditTrackMetadataModal({
  track,
  busy,
  onSave,
  onClose,
}: EditTrackMetadataModalProps) {
  const [title, setTitle] = useState("");
  const [artistName, setArtistName] = useState("");
  const [albumTitle, setAlbumTitle] = useState("");
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (track) {
      setTitle(track.title);
      setArtistName(track.artist_name);
      setAlbumTitle(track.album_title);
      setError(null);
    }
  }, [track]);

  useEffect(() => {
    if (!track) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "Escape" && !busy) onClose();
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [track, busy, onClose]);

  if (!track) return null;

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    try {
      await onSave(track.id, {
        title: title.trim(),
        artist_name: artistName.trim(),
        album_title: albumTitle.trim(),
      });
    } catch (err) {
      setError(api.normalizeInvokeError(err).message);
    }
  };

  return createPortal(
    <div
      className="aura-modal-backdrop"
      role="dialog"
      aria-modal="true"
      aria-labelledby="aura-edit-meta-title"
      onClick={() => {
        if (!busy) onClose();
      }}
    >
      <div className="aura-modal-card" onClick={(e) => e.stopPropagation()}>
        <div className="aura-modal-header">
          <div style={{ display: "flex", alignItems: "center", gap: 9 }}>
            <Pencil size={18} color="#FF6B00" />
            <h2 id="aura-edit-meta-title" className="aura-modal-title">
              Modifier les informations
            </h2>
          </div>
          <button
            type="button"
            className="aura-subtle-icon-btn"
            aria-label="Fermer"
            disabled={busy}
            onClick={onClose}
          >
            <X size={15} />
          </button>
        </div>

        <form onSubmit={handleSubmit} style={{ display: "grid", gap: 12 }}>
          <div>
            <label className="aura-field-label" htmlFor="edit-meta-title">
              Titre
            </label>
            <input
              id="edit-meta-title"
              type="text"
              required
              className="aura-input-field"
              value={title}
              onChange={(e) => setTitle(e.target.value)}
            />
          </div>
          <div>
            <label className="aura-field-label" htmlFor="edit-meta-artist">
              Artiste
            </label>
            <input
              id="edit-meta-artist"
              type="text"
              required
              className="aura-input-field"
              value={artistName}
              onChange={(e) => setArtistName(e.target.value)}
            />
          </div>
          <div>
            <label className="aura-field-label" htmlFor="edit-meta-album">
              Album
            </label>
            <input
              id="edit-meta-album"
              type="text"
              className="aura-input-field"
              value={albumTitle}
              onChange={(e) => setAlbumTitle(e.target.value)}
            />
          </div>

          {error && <div className="aura-modal-alert error">{error}</div>}

          <div className="aura-modal-footer">
            <button type="button" className="aura-pill-btn" disabled={busy} onClick={onClose}>
              Annuler
            </button>
            <button type="submit" className="aura-pill-btn accent" disabled={busy}>
              {busy ? "Enregistrement..." : "Enregistrer"}
            </button>
          </div>
        </form>
      </div>
    </div>,
    document.body,
  );
}

interface ReassignAudioModalProps {
  track: CloudTrack | null;
  busy: boolean;
  onSelectCandidate: (track: CloudTrack, candidate: YtmCandidate) => Promise<void>;
  onClose: () => void;
}

export function ReassignAudioModal({
  track,
  busy,
  onSelectCandidate,
  onClose,
}: ReassignAudioModalProps) {
  const [searchQuery, setSearchQuery] = useState("");
  const [loading, setLoading] = useState(false);
  const [candidates, setCandidates] = useState<YtmCandidate[]>([]);
  const [error, setError] = useState<string | null>(null);

  const loadCandidates = async (opts: {
    artist?: string;
    title?: string;
    query?: string;
  }) => {
    setLoading(true);
    setError(null);
    try {
      const items = await api.getAudioCandidates(
        opts.artist ?? null,
        opts.title ?? null,
        opts.query ?? null,
        10,
      );
      setCandidates(items);
    } catch (err) {
      setError(api.normalizeInvokeError(err).message);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    if (!track) return;
    setSearchQuery(`${track.artist_name} ${track.title}`.trim());
    void loadCandidates({ artist: track.artist_name, title: track.title });
  }, [track]);

  useEffect(() => {
    if (!track) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "Escape" && !busy) onClose();
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [track, busy, onClose]);

  if (!track) return null;

  return createPortal(
    <div
      className="aura-modal-backdrop"
      role="dialog"
      aria-modal="true"
      aria-labelledby="aura-reassign-title"
      onClick={() => {
        if (!busy) onClose();
      }}
    >
      <div className="aura-modal-card" style={{ maxWidth: 540 }} onClick={(e) => e.stopPropagation()}>
        <div className="aura-modal-header">
          <div style={{ display: "flex", alignItems: "center", gap: 9, minWidth: 0 }}>
            <SlidersHorizontal size={18} color="#FF6B00" style={{ flexShrink: 0 }} />
            <div style={{ minWidth: 0 }}>
              <h2 id="aura-reassign-title" className="aura-modal-title">
                Changer la version audio
              </h2>
              <div className="aura-ellipsis" style={{ fontSize: 12, color: "var(--aura-text-secondary)" }}>
                {track.title} — {track.artist_name}
              </div>
            </div>
          </div>
          <button
            type="button"
            className="aura-subtle-icon-btn"
            aria-label="Fermer"
            disabled={busy}
            onClick={onClose}
          >
            <X size={15} />
          </button>
        </div>

        <form
          style={{ display: "flex", gap: 8 }}
          onSubmit={(e) => {
            e.preventDefault();
            if (!searchQuery.trim()) return;
            void loadCandidates({ query: searchQuery.trim() });
          }}
        >
          <input
            type="search"
            className="aura-input-field"
            value={searchQuery}
            onChange={(e) => setSearchQuery(e.target.value)}
            placeholder="Rechercher une version YouTube Music..."
          />
          <button
            type="submit"
            className="aura-pill-btn"
            disabled={loading || !searchQuery.trim()}
          >
            <Search size={13} />
            Chercher
          </button>
        </form>

        {error && <div className="aura-modal-alert error">{error}</div>}

        {loading ? (
          <div style={{ display: "flex", flexDirection: "column", gap: 8 }}>
            <div className="aura-skeleton" />
            <div className="aura-skeleton" />
            <div className="aura-skeleton" />
          </div>
        ) : candidates.length === 0 ? (
          <div style={{ fontSize: 13, color: "var(--aura-text-secondary)", padding: "12px 0" }}>
            Aucune source alternative trouvée pour cette recherche.
          </div>
        ) : (
          <div className="aura-modal-list aura-scroll">
            {candidates.map((cand) => (
              <button
                key={cand.video_id}
                type="button"
                className="aura-modal-list-row"
                disabled={busy}
                onClick={() => void onSelectCandidate(track, cand)}
              >
                <CoverArt
                  src={cand.cover_uri}
                  alt={cand.title}
                  seed={cand.video_id}
                  size={42}
                  radius={4}
                />
                <div style={{ minWidth: 0, flex: 1 }}>
                  <div className="aura-ellipsis" style={{ fontSize: 13, fontWeight: 600 }}>
                    {cand.title}
                  </div>
                  <div className="aura-ellipsis" style={{ fontSize: 12, color: "var(--aura-text-secondary)" }}>
                    {cand.artist}
                    {cand.album ? ` • ${cand.album}` : ""}
                  </div>
                </div>
                {cand.duration && (
                  <span className="aura-tabular" style={{ fontSize: 12, color: "var(--aura-text-muted)" }}>
                    {cand.duration}
                  </span>
                )}
              </button>
            ))}
          </div>
        )}
      </div>
    </div>,
    document.body,
  );
}

interface DeleteCloudTrackModalProps {
  track: CloudTrack | null;
  busy: boolean;
  onConfirm: (track: CloudTrack) => Promise<void>;
  onClose: () => void;
}

export function DeleteCloudTrackModal({
  track,
  busy,
  onConfirm,
  onClose,
}: DeleteCloudTrackModalProps) {
  useEffect(() => {
    if (!track) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "Escape" && !busy) onClose();
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [track, busy, onClose]);

  if (!track) return null;

  return createPortal(
    <div
      className="aura-modal-backdrop"
      role="dialog"
      aria-modal="true"
      aria-labelledby="aura-delete-cloud-title"
      onClick={() => {
        if (!busy) onClose();
      }}
    >
      <div className="aura-modal-card" style={{ maxWidth: 420 }} onClick={(e) => e.stopPropagation()}>
        <div className="aura-modal-header">
          <div style={{ display: "flex", alignItems: "center", gap: 9 }}>
            <Trash2 size={18} color="#FF5252" />
            <h2 id="aura-delete-cloud-title" className="aura-modal-title">
              Supprimer du Cloud ?
            </h2>
          </div>
          <button
            type="button"
            className="aura-subtle-icon-btn"
            aria-label="Fermer"
            disabled={busy}
            onClick={onClose}
          >
            <X size={15} />
          </button>
        </div>

        <p style={{ fontSize: 13, color: "var(--aura-text-secondary)", lineHeight: 1.5 }}>
          Le fichier audio de <strong style={{ color: "#FFFFFF" }}>{track.title}</strong> ({track.artist_name}) sera retiré de votre espace Cloud personnel.
        </p>

        <div className="aura-modal-footer">
          <button type="button" className="aura-pill-btn" disabled={busy} onClick={onClose}>
            Annuler
          </button>
          <button
            type="button"
            className="aura-pill-btn danger"
            disabled={busy}
            onClick={() => void onConfirm(track)}
          >
            <Trash2 size={13} />
            {busy ? "Suppression..." : "Supprimer"}
          </button>
        </div>
      </div>
    </div>,
    document.body,
  );
}
