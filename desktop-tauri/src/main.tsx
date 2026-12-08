import React from "react";
import ReactDOM from "react-dom/client";
import "@fontsource-variable/fraunces";
import "@fontsource-variable/plus-jakarta-sans";
import "@fontsource-variable/bricolage-grotesque";
import "@fontsource/instrument-serif";
import "@fontsource-variable/dm-sans";
import "./styles/liquid-glass.css";
import "./styles/chromatic-gatefold.css";
import { App } from "./App";
import { MiniPlayerApp } from "./MiniPlayerApp";

const params = new URLSearchParams(window.location.search);
const isMiniPlayer = params.get("window") === "mini-player";

ReactDOM.createRoot(document.getElementById("root") as HTMLElement).render(
  <React.StrictMode>
    {isMiniPlayer ? <MiniPlayerApp /> : <App />}
  </React.StrictMode>
);
