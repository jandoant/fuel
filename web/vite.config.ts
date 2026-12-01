// Fuel web app (decision #59): React + shadcn/ui on top of the Kotlin engine (../engine, compiled to WebAssembly).
// The engine build (`./gradlew :engine:wasmJsBrowserProductionLibraryDistribution`) must exist before `vite build`.
import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";
import tailwindcss from "@tailwindcss/vite";
import path from "node:path";
import { fileURLToPath } from "node:url";

const __dirname = path.dirname(fileURLToPath(import.meta.url));

const engineDir = process.env.FUEL_ENGINE_DIR ?? path.resolve(__dirname, "../engine/build/dist/wasmJs/productionLibrary");

export default defineConfig({
  plugins: [react(), tailwindcss()],
  resolve: {
    alias: {
      "@": path.resolve(__dirname, "src"),
      "fuel-engine": path.join(engineDir, "fuel-engine.mjs"),
      // The engine bundle imports js-joda (kotlinx-datetime); resolve it from this package, not the engine folder.
      "@js-joda/core": path.resolve(__dirname, "node_modules/@js-joda/core"),
    },
  },
  build: { target: "es2022", outDir: "dist", emptyOutDir: true, chunkSizeWarningLimit: 1500 },
  optimizeDeps: { exclude: ["fuel-engine"] },
  server: { fs: { allow: [path.resolve(__dirname, ".."), engineDir] } },
});
