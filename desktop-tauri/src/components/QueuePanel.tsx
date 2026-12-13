import { ChevronDown, ChevronUp, Sparkles, X } from "lucide-react";
import {
  getActiveIndex,
  getActiveItem,
  type QueueState,
} from "../state/queueManager";
import { CoverArt } from "./CoverArt";

interface QueuePanelProps {
  queue: QueueState;
  contextTitle?: string | null;
  onClose: () => void;
  onJump: (internalId: string) => void;
  onMove: (sourceId: string, targetId: string) => void;
  onRemove: (internalId: string) => void;
}

export function QueuePanel({
  queue,
  contextTitle,
  onClose,
  onJump,
  onMove,
  onRemove,
}: QueuePanelProps) {
  const activeIndex = getActiveIndex(queue);
  const activeItem = getActiveItem(queue);
  const upcomingItems =
    activeIndex >= 0 ? queue.items.slice(activeIndex + 1) : queue.items;

  return (
    <aside className="aura-island aura-right-island" aria-label="File d'attente">
      <div className="aura-panel-header">
        <span className="aura-panel-title">File d&apos;attente</span>
        <button
          type="button"
          className="aura-subtle-icon-btn"
          title="Fermer la file d'attente"
          aria-label="Fermer la file d'attente"
          onClick={onClose}
        >
          <X size={14} />
        </button>
      </div>

      {!activeItem && upcomingItems.length === 0 ? (
        <div
          style={{
            padding: "8px 14px",
            fontSize: 12.5,
            color: "var(--aura-text-secondary)",
            lineHeight: 1.5,
          }}
        >
          Lancez un morceau pour remplir la file d&apos;attente.
        </div>
      ) : (
        <div className="aura-queue-scroll aura-scroll">
          {activeItem && (
            <div>
              <div className="aura-queue-label">Titre en cours de lecture</div>
              <div className="aura-queue-item">
                <CoverArt
                  src={activeItem.track.cover_uri}
                  alt={activeItem.track.title}
                  seed={`${activeItem.track.album_title}-${activeItem.track.artist_name}`}
                  size={40}
                  radius={4}
                />
                <div style={{ minWidth: 0, flex: 1 }}>
                  <div style={{ display: "flex", alignItems: "center", gap: 4, minWidth: 0 }}>
                    {activeItem.isDiscovery && (
                      <Sparkles size={11} color="#FF6B00" style={{ flexShrink: 0 }} />
                    )}
                    <div
                      className="aura-ellipsis"
                      style={{
                        fontSize: 13,
                        fontWeight: 500,
                        color: "var(--aura-accent)",
                      }}
                    >
                      {activeItem.track.title}
                    </div>
                  </div>
                  <div
                    className="aura-ellipsis"
                    style={{ fontSize: 12, color: "var(--aura-text-secondary)" }}
                  >
                    {activeItem.track.artist_name}
                  </div>
                </div>
              </div>
            </div>
          )}

          <div>
            <div className="aura-queue-label aura-ellipsis">
              {contextTitle ? `À suivre dans : ${contextTitle}` : "À suivre"}
            </div>
            {upcomingItems.length === 0 ? (
              <div
                style={{
                  padding: "4px 6px",
                  fontSize: 12,
                  color: "var(--aura-text-muted)",
                }}
              >
                Fin de la file d&apos;attente.
              </div>
            ) : (
              <div style={{ display: "flex", flexDirection: "column", gap: 2 }}>
                {upcomingItems.map((item, relIdx) => (
                  <div key={item.internalId} className="aura-queue-item">
                    <button
                      type="button"
                      style={{
                        display: "flex",
                        alignItems: "center",
                        gap: 8,
                        flex: 1,
                        minWidth: 0,
                        textAlign: "left",
                      }}
                      onClick={() => onJump(item.internalId)}
                    >
                      <CoverArt
                        src={item.track.cover_uri}
                        alt={item.track.title}
                        seed={`${item.track.album_title}-${item.track.artist_name}`}
                        size={38}
                        radius={4}
                      />
                      <div style={{ minWidth: 0, flex: 1 }}>
                        <div style={{ display: "flex", alignItems: "center", gap: 4, minWidth: 0 }}>
                          {item.isDiscovery && (
                            <Sparkles size={11} color="#FF6B00" style={{ flexShrink: 0 }} />
                          )}
                          <div
                            className="aura-ellipsis"
                            style={{
                              fontSize: 13,
                              fontWeight: 500,
                              color: "var(--aura-text-primary)",
                            }}
                          >
                            {item.track.title}
                          </div>
                        </div>
                        <div
                          className="aura-ellipsis"
                          style={{
                            fontSize: 12,
                            color: "var(--aura-text-secondary)",
                          }}
                        >
                          {item.track.artist_name}
                        </div>
                      </div>
                    </button>

                    <div className="aura-queue-hover-actions">
                      {relIdx > 0 && (
                        <button
                          type="button"
                          className="aura-queue-mini-btn"
                          title="Monter"
                          aria-label={`Monter ${item.track.title}`}
                          onClick={() =>
                            onMove(
                              item.internalId,
                              upcomingItems[relIdx - 1].internalId,
                            )
                          }
                        >
                          <ChevronUp size={13} />
                        </button>
                      )}
                      {relIdx + 1 < upcomingItems.length && (
                        <button
                          type="button"
                          className="aura-queue-mini-btn"
                          title="Descendre"
                          aria-label={`Descendre ${item.track.title}`}
                          onClick={() =>
                            onMove(
                              item.internalId,
                              upcomingItems[relIdx + 1].internalId,
                            )
                          }
                        >
                          <ChevronDown size={13} />
                        </button>
                      )}
                      <button
                        type="button"
                        className="aura-queue-mini-btn"
                        title="Retirer de la file"
                        aria-label={`Retirer ${item.track.title}`}
                        onClick={() => onRemove(item.internalId)}
                      >
                        <X size={13} />
                      </button>
                    </div>
                  </div>
                ))}
              </div>
            )}
          </div>
        </div>
      )}
    </aside>
  );
}
