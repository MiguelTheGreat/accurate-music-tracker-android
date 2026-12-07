import React from "react";
import { Home, BarChart3, RefreshCw, Settings, type LucideIcon } from "lucide-react";
import { BrandIcon } from "./BrandIcon";

export type NavTab = "home" | "stats" | "sync" | "settings";

interface NavigationRailProps {
  activeTab: NavTab;
  onSelect: (tab: NavTab) => void;
}

const NAV_ITEMS: { id: NavTab; label: string; icon: LucideIcon }[] = [
  { id: "home", label: "Home", icon: Home },
  { id: "stats", label: "Stats", icon: BarChart3 },
  { id: "sync", label: "Sync", icon: RefreshCw },
  { id: "settings", label: "Settings", icon: Settings },
];

export const NavigationRail: React.FC<NavigationRailProps> = ({ activeTab, onSelect }) => {
  const activeIndex = Math.max(
    0,
    NAV_ITEMS.findIndex((item) => item.id === activeTab)
  );
  // Each button is 58px tall + 8px gap = 66px step
  const indicatorOffset = activeIndex * 66;

  return (
    <aside className="nav-rail lg-regular" aria-label="Main navigation">
      <div className="nav-rail-top">
        <BrandIcon size={44} />

        <nav className="nav-items">
          <div
            className="nav-indicator"
            style={{ transform: `translateY(${indicatorOffset}px)` }}
            aria-hidden="true"
          />
          {NAV_ITEMS.map((item) => {
            const Icon = item.icon;
            const isActive = item.id === activeTab;
            return (
              <button
                key={item.id}
                type="button"
                className={`nav-item ${isActive ? "active" : ""}`}
                onClick={() => onSelect(item.id)}
                aria-current={isActive ? "page" : undefined}
              >
                <Icon size={20} />
                <span>{item.label}</span>
              </button>
            );
          })}
        </nav>
      </div>

      <span className="nav-version">v1.0</span>
    </aside>
  );
};
