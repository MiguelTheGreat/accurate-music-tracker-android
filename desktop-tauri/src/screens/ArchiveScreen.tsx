import React, { useCallback, useEffect, useMemo, useState } from "react";
import { Laptop, Music, Search, Smartphone } from "lucide-react";
import {
  formatDuration,
  formatShortTime,
  normalizeArtworkSrc,
  onLibraryUpdated,
  queryArchive,
  type EntityType,
  type RecentListenItem,
} from "../api/tauri";

export interface ArchiveScreenProps {
  onInspectEntity?: (type: EntityType, name: string, artist?: string | null) => void;
}

type DeviceFilter = "ALL" | "PC" | "PHONE";
type StatusFilter = "ALL" | "COMPLETED" | "SKIPPED";

const PAGE_SIZE = 40;

function isPhoneSource(sourceApp: string): boolean {
  const s = (sourceApp || "").trim();
  if (!s) return false;
  if (s.toLowerCase().endsWith(".exe") || s.includes("!")) return false;
  return /^(com|org|net|tv|fm|io|app|me|de|uk|jp|kr|in|ru|cn|br)\.[a-z0-9_]+(\.[a-z0-9_]+)+$/i.test(
    s
  );
}

export const ArchiveScreen: React.FC<ArchiveScreenProps> = ({ onInspectEntity }) => {
  const [search, setSearch] = useState("");
  const [debouncedSearch, setDebouncedSearch] = useState("");
  const [deviceFilter, setDeviceFilter] = useState<DeviceFilter>("ALL");
  const [statusFilter, setStatusFilter] = useState<StatusFilter>("ALL");
  const [sourceAppFilter, setSourceAppFilter] = useState<string>("");

  const [items, setItems] = useState<RecentListenItem[]>([]);
  const [backendSources, setBackendSources] = useState<string[]>([]);
  const [totalCount, setTotalCount] = useState(0);
  const [hasMore, setHasMore] = useState(false);
  const [isLoading, setIsLoading] = useState(false);
  const [isLoadingMore, setIsLoadingMore] = useState(false);

  useEffect(() => {
    const id = window.setTimeout(() => {
      setDebouncedSearch(search.trim());
    }, 220);
    return () => window.clearTimeout(id);
  }, [search]);

  const fetchPage = useCallback(
    async (offset: number, append: boolean) => {
      if (append) setIsLoadingMore(true);
      else setIsLoading(true);

      try {
        const page = await queryArchive({
          search: debouncedSearch || null,
          deviceFilter,
          sourceApp: sourceAppFilter || null,
          completedOnly: statusFilter === "COMPLETED",
          skippedOnly: statusFilter === "SKIPPED",
          limit: PAGE_SIZE,
          offset,
        });
        setItems((prev) => (append ? [...prev, ...page.items] : page.items));
        if (Array.isArray(page.availableSources)) {
          setBackendSources(page.availableSources);
        }
        setTotalCount(page.totalCount);
        setHasMore(page.hasMore);
      } catch {
        if (!append) {
          setItems([]);
          setTotalCount(0);
          setHasMore(false);
        }
      } finally {
        setIsLoading(false);
        setIsLoadingMore(false);
      }
    },
    [debouncedSearch, deviceFilter, sourceAppFilter, statusFilter]
  );

  useEffect(() => {
    void fetchPage(0, false);
  }, [fetchPage]);

  useEffect(() => {
    let active = true;
    let unlisten: (() => void) | undefined;
    void onLibraryUpdated(() => {
      if (active) void fetchPage(0, false);
    }).then((fn) => {
      if (active) unlisten = fn;
      else fn();
    });
    return () => {
      active = false;
      if (unlisten) unlisten();
    };
  }, [fetchPage]);

  const availableSources = useMemo(() => {
    const map = new Map<string, string>();
    for (const item of items) {
      if (item.sourceApp && !map.has(item.sourceApp)) {
        map.set(item.sourceApp, item.sourceAppName || item.sourceApp);
      }
    }
    for (const src of backendSources) {
      if (src && !map.has(src)) {
        map.set(src, src);
      }
    }
    return Array.from(map.entries()).sort((a, b) => a[1].localeCompare(b[1]));
  }, [items, backendSources]);

  const filteredItems = items;

  return (
    <div className="screen-stack" style={{ maxWidth: 1220, margin: "0 auto", width: "100%" }}>
      {/* Editorial Header */}
      <div className="screen-header" style={{ borderBottom: "1px solid var(--hairline)", paddingBottom: 18 }}>
        <div>
          <h1 className="display-heading" style={{ fontSize: 30, margin: 0 }}>
            Archive
          </h1>
          <p className="screen-subtitle" style={{ marginTop: 4 }}>
            Immutable listening ledger ·{" "}
            <span className="tabular-nums">{totalCount.toLocaleString()}</span> recorded plays
          </p>
        </div>

        {/* Search Input */}
        <div
          style={{
            position: "relative",
            width: "min(340px, 100%)",
            display: "flex",
            alignItems: "center",
          }}
        >
          <Search
            size={15}
            style={{
              position: "absolute",
              left: 12,
              color: "var(--ink-secondary)",
              pointerEvents: "none",
            }}
          />
          <input
            type="text"
            className="text-input"
            style={{ paddingLeft: 36, width: "100%" }}
            placeholder="Search tracks, artists, albums…"
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            aria-label="Search archive"
          />
        </div>
      </div>

      {/* Filter Bar — Open Editorial Canvas (no card wrapper) */}
      <div
        style={{
          display: "flex",
          flexWrap: "wrap",
          alignItems: "center",
          justifyContent: "space-between",
          gap: 12,
          paddingBottom: 12,
          borderBottom: "1px solid var(--hairline)",
        }}
      >
        <div style={{ display: "flex", flexWrap: "wrap", alignItems: "center", gap: 10 }}>
          {/* Device Filter */}
          <div className="segmented-control" role="tablist" aria-label="Device filter">
            {(["ALL", "PC", "PHONE"] as DeviceFilter[]).map((d) => (
              <button
                key={d}
                type="button"
                role="tab"
                aria-selected={deviceFilter === d}
                className={`segmented-btn ${deviceFilter === d ? "active" : ""}`}
                onClick={() => setDeviceFilter(d)}
              >
                {d === "ALL" ? "All Devices" : d === "PC" ? "PC" : "Phone"}
              </button>
            ))}
          </div>

          {/* Status Filter */}
          <div className="segmented-control" role="tablist" aria-label="Status filter">
            {(["ALL", "COMPLETED", "SKIPPED"] as StatusFilter[]).map((s) => (
              <button
                key={s}
                type="button"
                role="tab"
                aria-selected={statusFilter === s}
                className={`segmented-btn ${statusFilter === s ? "active" : ""}`}
                onClick={() => setStatusFilter(s)}
              >
                {s === "ALL" ? "All Plays" : s === "COMPLETED" ? "Completed" : "Skipped"}
              </button>
            ))}
          </div>
        </div>

        {/* Source App Dropdown */}
        <div style={{ display: "flex", alignItems: "center", gap: 8 }}>
          <label
            htmlFor="archive-source-select"
            style={{ fontSize: 12, color: "var(--ink-secondary)", fontWeight: 500 }}
          >
            Source
          </label>
          <select
            id="archive-source-select"
            className="text-input"
            style={{ width: "auto", minWidth: 160, padding: "6px 12px" }}
            value={sourceAppFilter}
            onChange={(e) => setSourceAppFilter(e.target.value)}
          >
            <option value="">All Sources</option>
            {availableSources.map(([id, label]) => (
              <option key={id} value={id}>
                {label}
              </option>
            ))}
          </select>
        </div>
      </div>

      {/* Hairline-divided Results */}
      <section className="editorial-section" style={{ borderTop: "none", paddingTop: 4 }}>
        {isLoading ? (
          <div style={{ padding: "32px 0", color: "var(--ink-secondary)", fontSize: 13.5 }}>
            Loading archive…
          </div>
        ) : filteredItems.length === 0 ? (
          <div style={{ padding: "32px 0", color: "var(--ink-secondary)", fontSize: 13.5 }}>
            No plays match your current filters.
          </div>
        ) : (
          <div>
            {filteredItems.map((item) => {
              const art = normalizeArtworkSrc(item.artworkBase64);
              const fromPhone =
                typeof item.isLocalDevice === "boolean"
                  ? !item.isLocalDevice
                  : isPhoneSource(item.sourceApp);
              return (
                <div
                  key={item.id}
                  className="editorial-row"
                  role="button"
                  tabIndex={0}
                  style={{ cursor: "pointer" }}
                  onClick={() => onInspectEntity?.("TRACK", item.title, item.artist)}
                  onKeyDown={(e) => {
                    if (e.key === "Enter" || e.key === " ") {
                      e.preventDefault();
                      onInspectEntity?.("TRACK", item.title, item.artist);
                    }
                  }}
                >
                  <div
                    className="recent-art"
                    style={{
                      width: 42,
                      height: 42,
                      minWidth: 42,
                      borderRadius: "var(--radius-sm)",
                    }}
                  >
                    {art ? <img src={art} alt={item.title} /> : <Music size={17} />}
                  </div>

                  <div className="recent-info" style={{ minWidth: 0, flex: 1 }}>
                    <div className="recent-title">{item.title}</div>
                    <div className="recent-sub">
                      {item.artist}
                      {item.album ? ` · ${item.album}` : ""}
                    </div>
                  </div>

                  {/* Origin Badge */}
                  <span
                    style={{
                      display: "inline-flex",
                      alignItems: "center",
                      gap: 5,
                      fontSize: 11.5,
                      fontWeight: 600,
                      padding: "3px 9px",
                      borderRadius: "var(--radius-pill)",
                      border: "1px solid var(--hairline-strong)",
                      color: "var(--ink-secondary)",
                      whiteSpace: "nowrap",
                    }}
                  >
                    {fromPhone ? <Smartphone size={12} /> : <Laptop size={12} />}
                    {fromPhone ? "Phone" : "PC"}
                  </span>

                  <div className="recent-right">
                    <span
                      className={`duration-pill tabular-nums ${item.wasSkipped ? "skipped" : ""}`}
                    >
                      {formatDuration(item.listenDurationMs)}
                      {item.wasSkipped ? " · Skipped" : ""}
                    </span>
                    <span className="recent-source tabular-nums">
                      {item.sourceAppName || item.sourceApp} · {formatShortTime(item.playedAt)}
                    </span>
                  </div>
                </div>
              );
            })}
          </div>
        )}

        {hasMore && (
          <div style={{ display: "flex", justifyContent: "center", paddingTop: 20 }}>
            <button
              type="button"
              className="btn"
              disabled={isLoadingMore}
              onClick={() => void fetchPage(items.length, true)}
            >
              {isLoadingMore ? "Loading…" : "Load More"}
            </button>
          </div>
        )}
      </section>
    </div>
  );
};
