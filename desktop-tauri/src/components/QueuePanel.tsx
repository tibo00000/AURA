import { ArrowDown, ArrowUp, Music, Trash2 } from "lucide-react";
import type { QueueState } from "../state/queueManager";

interface QueuePanelProps {
  queue: QueueState;
  onJump: (internalId: string) => void;
  onMove: (sourceId: string, targetId: string) => void;
  onRemove: (internalId: string) => void;
}

export function QueuePanel({ queue, onJump, onMove, onRemove }: QueuePanelProps) {
  return (
    <aside className="aura-queue-panel" aria-label="File d'attente">
      <div style={{ display: "flex", alignItems: "center", justifyContent: "space-between" }}>
        <h2 style={{ fontSize: 15, fontWeight: 700 }}>File d'attente</h2>
        <span style={{ fontSize: 12, color: "var(--text-muted)" }}>
          {queue.items.length} titre(s)
        </span>
      </div>

      {queue.items.length === 0 ? (
        <div style={{ fontSize: 12, color: "var(--text-muted)", lineHeight: 1.5 }}>
          Lancez un morceau depuis l'Accueil, la Bibliotheque Cloud ou la Recherche pour remplir la file d'attente.
        </div>
      ) : (
        <div className="aura-queue-list">
          {queue.items.map((item, idx) => {
            const isActive = item.internalId === queue.currentInternalId;
            return (
              <div
                key={item.internalId}
                className={`aura-queue-item ${isActive ? "active" : ""}`}
              >
                <button
                  type="button"
                  style={{
                    flex: 1,
                    minWidth: 0,
                    display: "flex",
                    alignItems: "center",
                    gap: 8,
                    textAlign: "left",
                  }}
                  onClick={() => onJump(item.internalId)}
                >
                  <div className="aura-cover" style={{ width: 34, height: 34 }}>
                    {item.track.cover_uri ? (
                      <img src={item.track.cover_uri} alt={item.track.title} loading="lazy" />
                    ) : (
                      <Music size={14} color={isActive ? "#FF6B00" : "#8F8F8F"} />
                    )}
                  </div>
                  <div style={{ minWidth: 0 }}>
                    <div
                      className="aura-ellipsis"
                      style={{
                        fontSize: 13,
                        fontWeight: isActive ? 600 : 500,
                        color: isActive ? "#FF9E00" : "#FFFFFF",
                      }}
                    >
                      {item.track.title}
                    </div>
                    <div className="aura-ellipsis" style={{ fontSize: 11, color: "var(--text-muted)" }}>
                      {item.track.artist_name}
                    </div>
                  </div>
                </button>

                <div style={{ display: "flex", gap: 2, flexShrink: 0 }}>
                  {idx > 0 && (
                    <button
                      type="button"
                      className="aura-icon-btn"
                      title="Monter"
                      onClick={() =>
                        onMove(item.internalId, queue.items[idx - 1].internalId)
                      }
                    >
                      <ArrowUp size={13} />
                    </button>
                  )}
                  {idx + 1 < queue.items.length && (
                    <button
                      type="button"
                      className="aura-icon-btn"
                      title="Descendre"
                      onClick={() =>
                        onMove(item.internalId, queue.items[idx + 1].internalId)
                      }
                    >
                      <ArrowDown size={13} />
                    </button>
                  )}
                  <button
                    type="button"
                    className="aura-icon-btn"
                    title="Retirer de la file"
                    onClick={() => onRemove(item.internalId)}
                  >
                    <Trash2 size={13} />
                  </button>
                </div>
              </div>
            );
          })}
        </div>
      )}
    </aside>
  );
}
