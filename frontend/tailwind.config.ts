import type { Config } from "tailwindcss";

const config: Config = {
  content: ["./src/**/*.{ts,tsx}"],
  theme: {
    extend: {
      colors: {
        ink: {
          950: "#09090B",
          900: "#0F0F13",
          850: "#141419",
          800: "#1A1A21",
          700: "#26262F",
          600: "#3A3A46",
        },
      },
      fontFamily: {
        sans: [
          "Inter",
          "ui-sans-serif",
          "system-ui",
          "-apple-system",
          "Segoe UI",
          "Roboto",
          "Helvetica Neue",
          "Arial",
          "sans-serif",
        ],
        mono: ["JetBrains Mono", "ui-monospace", "SFMono-Regular", "Menlo", "Consolas", "monospace"],
      },
      boxShadow: {
        "glow-emerald": "0 0 0 1px rgba(16,185,129,0.55), 0 0 24px rgba(16,185,129,0.45)",
        "glow-indigo": "0 0 0 1px rgba(129,140,248,0.6), 0 0 26px rgba(99,102,241,0.55)",
        "glow-amber": "0 0 0 1px rgba(245,158,11,0.5), 0 0 18px rgba(245,158,11,0.35)",
        glass: "0 1px 0 0 rgba(255,255,255,0.06) inset, 0 20px 60px -20px rgba(0,0,0,0.7)",
      },
      backgroundImage: {
        "grid-fade":
          "linear-gradient(to right, rgba(255,255,255,0.04) 1px, transparent 1px), linear-gradient(to bottom, rgba(255,255,255,0.04) 1px, transparent 1px)",
      },
      keyframes: {
        "pulse-amber": {
          "0%, 100%": { boxShadow: "0 0 0 1px rgba(245,158,11,0.45), 0 0 6px rgba(245,158,11,0.2)" },
          "50%": { boxShadow: "0 0 0 1px rgba(245,158,11,0.8), 0 0 18px rgba(245,158,11,0.55)" },
        },
        shimmer: {
          "0%": { backgroundPosition: "-200% 0" },
          "100%": { backgroundPosition: "200% 0" },
        },
      },
      animation: {
        "pulse-amber": "pulse-amber 1.6s ease-in-out infinite",
        shimmer: "shimmer 2.2s linear infinite",
      },
    },
  },
  plugins: [],
};

export default config;
