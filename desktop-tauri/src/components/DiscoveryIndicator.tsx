interface DiscoveryIndicatorProps {
  size?: number;
  title?: string;
}

/**
 * Emblème de découverte AURA (parité Android `DiscoveryIndicator.kt`) :
 * deux étoiles à 4 branches `#FF6B00` identifiant les titres issus des mix.
 */
export function DiscoveryIndicator({
  size = 16,
  title = "Découverte AURA",
}: DiscoveryIndicatorProps) {
  return (
    <svg
      width={size}
      height={size}
      viewBox="0 0 20 20"
      fill="none"
      role="img"
      aria-label={title}
      style={{ flexShrink: 0, display: "inline-block" }}
    >
      <title>{title}</title>
      {/* Grande étoile (centre 7.4, 11.6, rayon 6.4) */}
      <path
        d="M7.4 5.2 Q8.424 10.576 13.8 11.6 Q8.424 12.624 7.4 18.0 Q6.376 12.624 1.0 11.6 Q6.376 10.576 7.4 5.2 Z"
        fill="#FF6B00"
      />
      {/* Petite étoile (centre 15.8, 4.6, rayon 3.4) */}
      <path
        d="M15.8 1.2 Q16.344 4.056 19.2 4.6 Q16.344 5.144 15.8 8.0 Q15.256 5.144 12.4 4.6 Q15.256 4.056 15.8 1.2 Z"
        fill="#FF6B00"
      />
    </svg>
  );
}

interface DiscoveryCoverBadgeProps {
  size?: "sm" | "md";
}

export function DiscoveryCoverBadge({ size = "md" }: DiscoveryCoverBadgeProps) {
  return (
    <span
      className={`aura-discovery-cover-badge ${size === "sm" ? "sm" : ""}`}
      title="Découverte AURA"
    >
      <DiscoveryIndicator size={size === "sm" ? 11 : 16} />
    </span>
  );
}
