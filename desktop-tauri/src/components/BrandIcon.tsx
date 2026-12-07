import React from "react";

interface BrandIconProps {
  size?: number;
  className?: string;
}

export const BrandIcon: React.FC<BrandIconProps> = ({ size = 24, className }) => {
  const uid = React.useId().replace(/:/g, "");
  return (
    <svg
      width={size}
      height={size}
      viewBox="0 0 64 64"
      fill="none"
      xmlns="http://www.w3.org/2000/svg"
      className={className}
      aria-label="Collecto"
    >
      <defs>
        <linearGradient id={`bg-${uid}`} x1="6" y1="4" x2="58" y2="60" gradientUnits="userSpaceOnUse">
          <stop offset="0%" stopColor="#161D36" />
          <stop offset="55%" stopColor="#0E1325" />
          <stop offset="100%" stopColor="#090C18" />
        </linearGradient>
        <radialGradient id={`glow1-${uid}`} cx="24%" cy="22%" r="60%">
          <stop offset="0%" stopColor="#2AC4C4" stopOpacity="0.55" />
          <stop offset="100%" stopColor="#2AC4C4" stopOpacity="0" />
        </radialGradient>
        <radialGradient id={`glow2-${uid}`} cx="78%" cy="80%" r="58%">
          <stop offset="0%" stopColor="#7C5CFF" stopOpacity="0.55" />
          <stop offset="100%" stopColor="#7C5CFF" stopOpacity="0" />
        </radialGradient>
        <linearGradient id={`rim-${uid}`} x1="12" y1="12" x2="52" y2="52" gradientUnits="userSpaceOnUse">
          <stop offset="0%" stopColor="#FFFFFF" stopOpacity="0.65" />
          <stop offset="50%" stopColor="#7C5CFF" stopOpacity="0.25" />
          <stop offset="100%" stopColor="#2AC4C4" stopOpacity="0.45" />
        </linearGradient>
      </defs>

      <rect x="2" y="2" width="60" height="60" rx="16" fill={`url(#bg-${uid})`} />
      <rect x="2" y="2" width="60" height="60" rx="16" fill={`url(#glow1-${uid})`} />
      <rect x="2" y="2" width="60" height="60" rx="16" fill={`url(#glow2-${uid})`} />
      <rect x="2.5" y="2.5" width="59" height="59" rx="15.5" stroke={`url(#rim-${uid})`} strokeOpacity="0.6" />

      {/* Frosted glass disc */}
      <circle cx="32" cy="32" r="20" fill="#FFFFFF" fillOpacity="0.08" stroke={`url(#rim-${uid})`} strokeWidth="1.4" />

      {/* Waveform accent bars */}
      <rect x="16.5" y="28" width="2.8" height="10" rx="1.4" fill="#2AC4C4" fillOpacity="0.9" />
      <rect x="21" y="24" width="2.8" height="16" rx="1.4" fill="#0A84FF" fillOpacity="0.95" />

      {/* Beamed double-note */}
      <path
        d="M30 41V22.5L45 19.5V37.5"
        stroke="#FFFFFF"
        strokeWidth="3.2"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
      <path d="M30 27.5L45 24.5" stroke="#FFFFFF" strokeWidth="2.4" strokeLinecap="round" strokeOpacity="0.85" />
      <circle cx="27.2" cy="41.5" r="4" fill="#FFFFFF" />
      <circle cx="42.2" cy="38.2" r="4" fill="#FFFFFF" />
    </svg>
  );
};
