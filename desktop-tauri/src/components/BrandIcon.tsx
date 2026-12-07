import React from "react";
import collectoIcon from "../assets/collecto-icon.png";

interface BrandIconProps {
  size?: number;
  className?: string;
}

export const BrandIcon: React.FC<BrandIconProps> = ({ size = 24, className }) => {
  return (
    <img
      src={collectoIcon}
      alt="Collecto"
      width={size}
      height={size}
      className={className}
      draggable={false}
      style={{
        width: size,
        height: size,
        borderRadius: "24%",
        objectFit: "cover",
        display: "block",
        flexShrink: 0,
      }}
    />
  );
};
