import react from "@vitejs/plugin-react";
import { defineConfig } from "vite";

export default defineConfig({
  plugins: [react()],
  // En développement, l'API est servie sous la même adresse : pas de CORS.
  server: { port: 5173, proxy: { "/api": "http://localhost:8080" } },
});
