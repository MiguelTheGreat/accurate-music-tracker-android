import type { Transition } from "motion/react";
import type { MotionLevel } from "../../api/tauri";

/**
 * Unified Apple iOS 26 / macOS Tahoe-calibrated spring presets for Collecto PC,
 * matching Android's CollectoMotion.kt taxonomy (EXPRESSIVE | SUBTLE | REDUCED).
 */
export function dropletSpring(motionLevel: MotionLevel = "EXPRESSIVE"): Transition {
  if (motionLevel === "REDUCED") return { duration: 0.01 };
  if (motionLevel === "SUBTLE") return { type: "spring", stiffness: 440, damping: 36, mass: 0.85 };
  return { type: "spring", stiffness: 420, damping: 24, mass: 0.85 };
}

export function fluidContainerSpring(motionLevel: MotionLevel = "EXPRESSIVE"): Transition {
  if (motionLevel === "REDUCED") return { duration: 0.01 };
  if (motionLevel === "SUBTLE") return { type: "spring", stiffness: 400, damping: 36, mass: 0.9 };
  return { type: "spring", stiffness: 360, damping: 28, mass: 0.9 };
}

export function sheetBloomSpring(motionLevel: MotionLevel = "EXPRESSIVE"): Transition {
  if (motionLevel === "REDUCED") return { duration: 0.01 };
  if (motionLevel === "SUBTLE") return { type: "spring", stiffness: 380, damping: 36, mass: 0.95 };
  return { type: "spring", stiffness: 340, damping: 29, mass: 0.92 };
}

export function tabMomentumSpring(motionLevel: MotionLevel = "EXPRESSIVE"): Transition {
  if (motionLevel === "REDUCED") return { duration: 0.01 };
  if (motionLevel === "SUBTLE") return { type: "spring", stiffness: 460, damping: 40, mass: 0.85 };
  return { type: "spring", stiffness: 440, damping: 34, mass: 0.85 };
}
