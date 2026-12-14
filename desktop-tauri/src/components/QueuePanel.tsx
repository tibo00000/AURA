import { useEffect, useRef, useState } from "react";
import { GripVertical, X } from "lucide-react";
import {
  computeDropTargetIndex,
  getActiveIndex,
  getActiveItem,
  type QueueState,
} from "../state/queueManager";
import { CoverArt } from "./CoverArt";
import { DiscoveryIndicator } from "./DiscoveryIndicator";

interface QueuePanelProps {
  queue: QueueState;
  contextTitle?: string | null;
  onClose: () => void;
  onJump: (internalId: string) => void;
  onMove: (sourceId: string, targetId: string) => void;
  onRemove: (internalId: string) => void;
}

interface DragState {
  activeId: string;
  fromIdx: number;
  startY: number;
  dragging: boolean;
  dropSlot: number | null;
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

  const listRef = useRef<HTMLDivElement | null>(null);
  const suppressNextClickRef = useRef(false);
  const dragStateRef = useRef<DragState | null>(null);
  const [dragState, setDragState] = useState<DragState | null>(null);

  const upcomingRef = useRef(upcomingItems);
  upcomingRef.current = upcomingItems;
  const onMoveRef = useRef(onMove);
  onMoveRef.current = onMove;

  useEffect(() => {
    const computeSlot = (clientY: number): number => {
      const container = listRef.current;
      if (!container) return 0;
      const rows = Array.from(
        container.querySelectorAll<HTMLElement>("[data-queue-upcoming='true']"),
      );
      for (let i = 0; i < rows.length; i += 1) {
        const rect = rows[i].getBoundingClientRect();
        if (clientY < rect.top + rect.height / 2) {
          return i;
        }
      }
      return rows.length;
    };

    const handlePointerMove = (e: PointerEvent) => {
      const current = dragStateRef.current;
      if (!current) return;
      const deltaY = Math.abs(e.clientY - current.startY);
      const dragging = current.dragging || deltaY >= 5;
      if (!dragging) return;

      suppressNextClickRef.current = true;
      const dropSlot = computeSlot(e.clientY);
      const next: DragState = { ...current, dragging: true, dropSlot };
      dragStateRef.current = next;
      setDragState(next);
    };

    const finishDrag = () => {
      const current = dragStateRef.current;
      if (!current) return;
      dragStateRef.current = null;
      setDragState(null);
      document.body.classList.remove("aura-grabbing");

      const items = upcomingRef.current;
      if (current.dragging && current.dropSlot !== null && items.length > 1) {
        const targetIdx = computeDropTargetIndex(
          current.fromIdx,
          current.dropSlot,
          items.length,
        );
        if (targetIdx !== current.fromIdx) {
          const sourceItem = items[current.fromIdx];
          const targetItem = items[targetIdx];
          if (sourceItem && targetItem) {
            onMoveRef.current(sourceItem.internalId, targetItem.internalId);
          }
        }
      }

      if (current.dragging) {
        window.setTimeout(() => {
          suppressNextClickRef.current = false;
        }, 60);
      }
    };

    window.addEventListener("pointermove", handlePointerMove);
    window.addEventListener("pointerup", finishDrag);
    window.addEventListener("pointercancel", finishDrag);
    return () => {
      window.removeEventListener("pointermove", handlePointerMove);
      window.removeEventListener("pointerup", finishDrag);
      window.removeEventListener("pointercancel", finishDrag);
      document.body.classList.remove("aura-grabbing");
    };
  }, []);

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
                  <div style={{ display: "flex", alignItems: "center", gap: 5, minWidth: 0 }}>
                    {activeItem.isDiscovery && activeItem.track.library_visible === false && (
                      <DiscoveryIndicator size={14} />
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
              <div
                ref={listRef}
                style={{ display: "flex", flexDirection: "column", gap: 2 }}
              >
                {upcomingItems.map((item, relIdx) => {
                  const isDragging =
                    dragState?.dragging && dragState.activeId === item.internalId;
                  const dropBefore =
                    dragState?.dragging && dragState.dropSlot === relIdx;
                  const dropAfter =
                    dragState?.dragging &&
                    relIdx === upcomingItems.length - 1 &&
                    dragState.dropSlot === upcomingItems.length;

                  const isDiscoveryOnly = Boolean(
                    item.isDiscovery && item.track.library_visible === false,
                  );

                  return (
                    <div
                      key={item.internalId}
                      data-queue-upcoming="true"
                      data-queue-id={item.internalId}
                      className={`aura-queue-item aura-queue-draggable ${isDragging ? "is-dragging" : ""} ${dropBefore ? "is-drop-before" : ""} ${dropAfter ? "is-drop-after" : ""}`}
                      onPointerDown={(e) => {
                        if (e.button !== 0) return;
                        if (
                          (e.target as HTMLElement).closest(
                            "[data-queue-remove='true']",
                          )
                        ) {
                          return;
                        }
                        suppressNextClickRef.current = false;
                        const next: DragState = {
                          activeId: item.internalId,
                          fromIdx: relIdx,
                          startY: e.clientY,
                          dragging: false,
                          dropSlot: null,
                        };
                        dragStateRef.current = next;
                        setDragState(next);
                        document.body.classList.add("aura-grabbing");
                      }}
                    >
                      <span
                        className="aura-queue-grip"
                        title="Glisser pour réorganiser"
                        aria-hidden="true"
                      >
                        <GripVertical size={14} />
                      </span>

                      <button
                        type="button"
                        style={{
                          display: "flex",
                          alignItems: "center",
                          gap: 8,
                          flex: 1,
                          minWidth: 0,
                          textAlign: "left",
                          cursor: "inherit",
                        }}
                        onClick={() => {
                          if (suppressNextClickRef.current) return;
                          onJump(item.internalId);
                        }}
                      >
                        <CoverArt
                          src={item.track.cover_uri}
                          alt={item.track.title}
                          seed={`${item.track.album_title}-${item.track.artist_name}`}
                          size={38}
                          radius={4}
                        />
                        <div style={{ minWidth: 0, flex: 1 }}>
                          <div style={{ display: "flex", alignItems: "center", gap: 5, minWidth: 0 }}>
                            {isDiscoveryOnly && <DiscoveryIndicator size={13} />}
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
                        <button
                          type="button"
                          data-queue-remove="true"
                          className="aura-queue-mini-btn"
                          title="Retirer de la file"
                          aria-label={`Retirer ${item.track.title}`}
                          onClick={(e) => {
                            e.stopPropagation();
                            onRemove(item.internalId);
                          }}
                        >
                          <X size={13} />
                        </button>
                      </div>
                    </div>
                  );
                })}
              </div>
            )}
          </div>
        </div>
      )}
    </aside>
  );
}
