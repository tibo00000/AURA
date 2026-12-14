import { useState } from "react";
import { Heart } from "lucide-react";
import type { CloudTrack } from "../types";
import { getDeterministicPalette, getMonogram } from "../utils/libraryCatalog";

interface CoverArtProps {
  src: string | null | undefined;
  alt: string;
  seed?: string;
  size?: number;
  fluid?: boolean;
  radius?: number;
  round?: boolean;
  className?: string;
  shadow?: boolean;
}

export function CoverArt({
  src,
  alt,
  seed,
  size = 42,
  fluid = false,
  radius = 5,
  round = false,
  className = "",
  shadow = false,
}: CoverArtProps) {
  const [failedSrc, setFailedSrc] = useState<string | null>(null);
  const showImage = Boolean(src && src !== failedSrc);
  const effectiveSeed = seed || alt || "aura";
  const fontSize = fluid ? 24 : size >= 110 ? 28 : size >= 44 ? 13 : 10;

  return (
    <div
      className={className}
      style={{
        position: "relative",
        width: fluid ? "100%" : size,
        height: fluid ? undefined : size,
        aspectRatio: fluid ? "1 / 1" : undefined,
        minWidth: 0,
        minHeight: 0,
        borderRadius: round ? "50%" : `${radius}px`,
        background: getDeterministicPalette(effectiveSeed),
        overflow: "hidden",
        display: "flex",
        alignItems: "center",
        justifyContent: "center",
        flexShrink: 0,
        boxShadow: shadow
          ? "0 10px 26px rgba(0, 0, 0, 0.52)"
          : "0 4px 12px rgba(0, 0, 0, 0.36)",
        fontWeight: 700,
        fontSize,
        letterSpacing: "0.04em",
        color: "rgba(255, 255, 255, 0.9)",
      }}
    >
      {showImage && src ? (
        <img
          src={src}
          alt={alt}
          loading="lazy"
          style={{
            position: "absolute",
            inset: 0,
            width: "100%",
            height: "100%",
            objectFit: "cover",
            display: "block",
          }}
          onError={() => setFailedSrc(src)}
        />
      ) : (
        <span aria-hidden="true">{getMonogram(alt)}</span>
      )}
    </div>
  );
}

interface MosaicCoverProps {
  tracks: readonly CloudTrack[];
  fallbackLabel: string;
  size?: number;
  fluid?: boolean;
  radius?: number;
  className?: string;
  shadow?: boolean;
}

export function MosaicCover({
  tracks,
  fallbackLabel,
  size = 42,
  fluid = false,
  radius = 5,
  className = "",
  shadow = false,
}: MosaicCoverProps) {
  if (tracks.length < 4) {
    const first = tracks[0];
    return (
      <CoverArt
        src={first?.cover_uri}
        alt={first?.album_title || fallbackLabel}
        seed={first?.id || fallbackLabel}
        size={size}
        fluid={fluid}
        radius={radius}
        className={className}
        shadow={shadow}
      />
    );
  }

  const tiles = tracks.slice(0, 4);
  const fontSize = fluid ? 13 : size >= 110 ? 13 : 8;

  return (
    <div
      className={className}
      style={{
        position: "relative",
        width: fluid ? "100%" : size,
        height: fluid ? undefined : size,
        aspectRatio: fluid ? "1 / 1" : undefined,
        minWidth: 0,
        minHeight: 0,
        borderRadius: `${radius}px`,
        overflow: "hidden",
        display: "grid",
        gridTemplateColumns: "repeat(2, minmax(0, 1fr))",
        gridTemplateRows: "repeat(2, minmax(0, 1fr))",
        flexShrink: 0,
        boxShadow: shadow
          ? "0 10px 26px rgba(0, 0, 0, 0.52)"
          : "0 4px 12px rgba(0, 0, 0, 0.36)",
      }}
    >
      {tiles.map((t, i) => (
        <div
          key={`${t.id}-${i}`}
          style={{
            position: "relative",
            minWidth: 0,
            minHeight: 0,
            background: getDeterministicPalette(`${t.album_title}-${t.artist_name}`),
            display: "flex",
            alignItems: "center",
            justifyContent: "center",
            fontSize,
            fontWeight: 700,
            color: "rgba(255, 255, 255, 0.88)",
            overflow: "hidden",
          }}
        >
          {t.cover_uri ? (
            <img
              src={t.cover_uri}
              alt={t.title}
              loading="lazy"
              style={{
                position: "absolute",
                inset: 0,
                width: "100%",
                height: "100%",
                objectFit: "cover",
                display: "block",
              }}
            />
          ) : (
            <span aria-hidden="true">{getMonogram(t.title)}</span>
          )}
        </div>
      ))}
    </div>
  );
}

interface LikedCoverProps {
  size?: number;
  fluid?: boolean;
  radius?: number;
  className?: string;
  shadow?: boolean;
}

export function LikedCover({
  size = 42,
  fluid = false,
  radius = 5,
  className = "",
  shadow = false,
}: LikedCoverProps) {
  const iconSize = fluid ? 44 : size >= 110 ? 48 : size >= 48 ? 20 : 17;
  return (
    <div
      className={className}
      style={{
        position: "relative",
        width: fluid ? "100%" : size,
        height: fluid ? undefined : size,
        aspectRatio: fluid ? "1 / 1" : undefined,
        minWidth: 0,
        minHeight: 0,
        borderRadius: `${radius}px`,
        background: "linear-gradient(135deg, #FF6B00 0%, #9E3D00 100%)",
        display: "flex",
        alignItems: "center",
        justifyContent: "center",
        flexShrink: 0,
        boxShadow: shadow
          ? "0 12px 28px rgba(0, 0, 0, 0.55)"
          : "0 4px 12px rgba(0, 0, 0, 0.36)",
      }}
    >
      <Heart size={iconSize} fill="#FFFFFF" stroke="#FFFFFF" />
    </div>
  );
}
