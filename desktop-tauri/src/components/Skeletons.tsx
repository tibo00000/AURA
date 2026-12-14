import type { CSSProperties } from "react";

interface SkelProps {
  width?: number | string;
  height?: number | string;
  radius?: number | string;
  circle?: boolean;
  className?: string;
  style?: CSSProperties;
}

const TITLE_WIDTHS = ["64%", "52%", "72%", "58%", "46%", "68%"];
const ARTIST_WIDTHS = ["38%", "44%", "32%", "48%", "36%", "42%"];
const ALBUM_WIDTHS = ["56%", "68%", "48%", "62%", "52%", "60%"];

export function Skel({
  width = "100%",
  height = 12,
  radius = 4,
  circle = false,
  className = "",
  style,
}: SkelProps) {
  return (
    <span
      aria-hidden="true"
      className={`aura-skel ${className}`.trim()}
      style={{
        width,
        height,
        borderRadius: circle ? "50%" : radius,
        ...style,
      }}
    />
  );
}

interface TrackRowsSkeletonProps {
  count?: number;
  showDate?: boolean;
  mixColumns?: boolean;
}

export function TrackRowsSkeleton({
  count = 6,
  showDate = true,
  mixColumns = false,
}: TrackRowsSkeletonProps) {
  const rows = Array.from({ length: count });

  return (
    <div style={{ display: "flex", flexDirection: "column", gap: 2 }} aria-hidden="true">
      {rows.map((_, idx) => {
        const titleW = TITLE_WIDTHS[idx % TITLE_WIDTHS.length];
        const artistW = ARTIST_WIDTHS[idx % ARTIST_WIDTHS.length];
        const albumW = ALBUM_WIDTHS[idx % ALBUM_WIDTHS.length];

        if (mixColumns) {
          return (
            <div key={idx} className="aura-mix-row aura-skel-row">
              <div style={{ display: "flex", justifyContent: "center" }}>
                <Skel width={12} height={11} radius={3} />
              </div>
              <div style={{ display: "flex", alignItems: "center", gap: 10, minWidth: 0 }}>
                <Skel width={36} height={36} radius={4} />
                <div style={{ flex: 1, minWidth: 0, display: "flex", flexDirection: "column", gap: 6 }}>
                  <Skel width={titleW} height={12} />
                  <Skel width={artistW} height={10} />
                </div>
              </div>
              <Skel width={albumW} height={11} />
              <div style={{ display: "flex", justifyContent: "center" }}>
                <Skel width={46} height={22} radius={999} />
              </div>
              <div style={{ display: "flex", justifyContent: "flex-end" }}>
                <Skel width={34} height={11} radius={3} />
              </div>
              <span />
            </div>
          );
        }

        return (
          <div
            key={idx}
            className={`aura-track-row aura-skel-row ${showDate ? "" : "no-date"}`}
          >
            <div style={{ display: "flex", justifyContent: "center" }}>
              <Skel width={12} height={11} radius={3} />
            </div>
            <div style={{ display: "flex", alignItems: "center", gap: 10, minWidth: 0 }}>
              <Skel width={36} height={36} radius={4} />
              <div style={{ flex: 1, minWidth: 0, display: "flex", flexDirection: "column", gap: 6 }}>
                <Skel width={titleW} height={12} />
                <Skel width={artistW} height={10} />
              </div>
            </div>
            <Skel width={albumW} height={11} />
            {showDate && <Skel className="aura-col-added" width="66%" height={11} />}
            <span />
            <div style={{ display: "flex", justifyContent: "flex-end" }}>
              <Skel width={32} height={11} radius={3} />
            </div>
            <span />
          </div>
        );
      })}
    </div>
  );
}

export function HomeSkeleton() {
  return (
    <div style={{ display: "flex", flexDirection: "column", gap: 26 }} aria-hidden="true">
      <section>
        <div className="aura-section-header">
          <Skel width={178} height={20} radius={5} />
        </div>
        <div className="aura-recent-rail" style={{ overflow: "hidden" }}>
          {Array.from({ length: 5 }).map((_, idx) => (
            <div key={idx} className="aura-media-card aura-recent-context-card aura-skel-row">
              <div className="aura-recent-context-art">
                <Skel width="100%" height="100%" radius={6} />
              </div>
              <Skel width={idx % 2 === 0 ? "78%" : "64%"} height={13} />
              <Skel width={idx % 2 === 0 ? "58%" : "48%"} height={11} style={{ marginTop: 6 }} />
            </div>
          ))}
        </div>
      </section>

      <section>
        <div className="aura-section-header">
          <Skel width={132} height={20} radius={5} />
        </div>
        <div className="aura-discovery-grid">
          {Array.from({ length: 2 }).map((_, idx) => (
            <div key={idx} className="aura-discovery-card aura-skel-row">
              <Skel width={88} height={88} radius={6} />
              <div style={{ flex: 1, minWidth: 0, display: "flex", flexDirection: "column", gap: 8 }}>
                <Skel width={idx === 0 ? "68%" : "58%"} height={15} radius={4} />
                <Skel width={idx === 0 ? "46%" : "42%"} height={12} radius={4} />
              </div>
            </div>
          ))}
        </div>
      </section>

      <section>
        <div className="aura-section-header">
          <div style={{ display: "flex", flexDirection: "column", gap: 6 }}>
            <Skel width={148} height={20} radius={5} />
            <Skel width={186} height={11} radius={4} />
          </div>
          <Skel width={74} height={28} radius={999} />
        </div>
        <TrackRowsSkeleton count={5} showDate />
      </section>
    </div>
  );
}

export function SidebarPlaylistsSkeleton({ count = 5 }: { count?: number }) {
  return (
    <div style={{ display: "flex", flexDirection: "column", gap: 2 }} aria-hidden="true">
      {Array.from({ length: count }).map((_, idx) => (
        <div key={idx} className="aura-lib-row aura-skel-row">
          <Skel width={42} height={42} radius={5} />
          <div style={{ flex: 1, minWidth: 0, display: "flex", flexDirection: "column", gap: 6 }}>
            <Skel width={idx % 2 === 0 ? "72%" : "58%"} height={12} />
            <Skel width={idx % 2 === 0 ? "52%" : "44%"} height={10} />
          </div>
        </div>
      ))}
    </div>
  );
}

export function SearchResultsSkeleton() {
  return (
    <div style={{ display: "flex", flexDirection: "column", gap: 24 }} aria-hidden="true">
      <div className="aura-search-top-grid">
        <section>
          <div className="aura-section-header">
            <Skel width={132} height={16} radius={4} />
          </div>
          <div className="aura-media-card aura-best-result-card aura-skel-row">
            <Skel width={84} height={84} circle />
            <Skel width="56%" height={20} radius={5} />
            <Skel width="32%" height={12} radius={4} />
          </div>
        </section>

        <section>
          <div className="aura-section-header">
            <Skel width={72} height={16} radius={4} />
          </div>
          <div style={{ display: "flex", flexDirection: "column", gap: 4 }}>
            {Array.from({ length: 4 }).map((_, idx) => (
              <div
                key={idx}
                className="aura-track-row no-date aura-skel-row"
                style={{
                  minHeight: 46,
                  padding: "4px 8px",
                  gridTemplateColumns: "36px minmax(0, 1fr) 26px 42px",
                }}
              >
                <Skel width={36} height={36} radius={4} />
                <div style={{ flex: 1, minWidth: 0, display: "flex", flexDirection: "column", gap: 6 }}>
                  <Skel width={TITLE_WIDTHS[idx % TITLE_WIDTHS.length]} height={12} />
                  <Skel width={ARTIST_WIDTHS[idx % ARTIST_WIDTHS.length]} height={10} />
                </div>
                <span />
                <div style={{ display: "flex", justifyContent: "flex-end" }}>
                  <Skel width={30} height={11} radius={3} />
                </div>
              </div>
            ))}
          </div>
        </section>
      </div>

      <section>
        <div className="aura-section-header">
          <Skel width={96} height={16} radius={4} />
        </div>
        <CatalogCardsSkeleton count={5} />
      </section>
    </div>
  );
}

export function CatalogCardsSkeleton({
  count = 4,
  round = false,
}: {
  count?: number;
  round?: boolean;
}) {
  return (
    <div className="aura-media-grid" aria-hidden="true">
      {Array.from({ length: count }).map((_, idx) => (
        <div key={idx} className="aura-media-card aura-skel-row">
          <div style={{ width: "100%", aspectRatio: "1 / 1", marginBottom: 10 }}>
            <Skel width="100%" height="100%" circle={round} radius={6} />
          </div>
          <Skel width={idx % 2 === 0 ? "78%" : "64%"} height={13} />
          <Skel width="48%" height={11} style={{ marginTop: 6 }} />
        </div>
      ))}
    </div>
  );
}

export function CandidateRowsSkeleton({ count = 4 }: { count?: number }) {
  return (
    <div style={{ display: "flex", flexDirection: "column", gap: 4 }} aria-hidden="true">
      {Array.from({ length: count }).map((_, idx) => (
        <div key={idx} className="aura-modal-list-row aura-skel-row">
          <Skel width={42} height={42} radius={4} />
          <div style={{ flex: 1, minWidth: 0, display: "flex", flexDirection: "column", gap: 6 }}>
            <Skel width={TITLE_WIDTHS[idx % TITLE_WIDTHS.length]} height={12} />
            <Skel width={ARTIST_WIDTHS[idx % ARTIST_WIDTHS.length]} height={10} />
          </div>
          <Skel width={32} height={11} radius={3} />
        </div>
      ))}
    </div>
  );
}

export function ProcedureCardsSkeleton({ count = 2 }: { count?: number }) {
  return (
    <div style={{ display: "flex", flexDirection: "column", gap: 10 }} aria-hidden="true">
      {Array.from({ length: count }).map((_, idx) => (
        <div key={idx} className="aura-surface-card">
          <div style={{ display: "flex", justifyContent: "space-between", gap: 12 }}>
            <Skel width={idx === 0 ? "44%" : "38%"} height={14} radius={4} />
            <Skel width={64} height={12} radius={4} />
          </div>
          <Skel width="86%" height={11} radius={4} />
          <Skel width="62%" height={11} radius={4} />
        </div>
      ))}
    </div>
  );
}
