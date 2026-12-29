import "leaflet/dist/leaflet.css";

import L from "leaflet";
import { useEffect, useRef } from "react";

import type { Driver } from "./api";

/** Carte des chauffeurs. Les marqueurs sont déplacés, pas recréés : ils glissent sans clignoter. */
export function FleetMap({ drivers }: { drivers: Driver[] }) {
  const box = useRef<HTMLDivElement>(null);
  const map = useRef<L.Map | null>(null);
  const markers = useRef(new Map<string, L.CircleMarker>());

  useEffect(() => {
    const created = L.map(box.current!).setView([48.8606, 2.3376], 12);
    L.tileLayer("https://tile.openstreetmap.org/{z}/{x}/{y}.png", {
      maxZoom: 19,
      attribution: "© contributeurs OpenStreetMap",
    }).addTo(created);
    map.current = created;
    const known = markers.current;
    return () => {
      created.remove();
      known.clear();
    };
  }, []);

  useEffect(() => {
    if (!map.current) return;
    const seen = new Set<string>();
    for (const d of drivers) {
      seen.add(d.id);
      const style = { fillColor: d.rideStatus ? "#b45309" : "#15803d", color: "#ffffff", weight: 2, fillOpacity: 1, radius: 8 };
      let marker = markers.current.get(d.id);
      if (!marker) {
        marker = L.circleMarker(d.position, style).addTo(map.current);
        markers.current.set(d.id, marker);
      }
      marker.setLatLng(d.position).setStyle(style);
      // Élément créé à la main : un nom ne peut pas injecter de HTML.
      const label = document.createElement("span");
      label.textContent = `${d.name}, ${d.vehicle}${d.rideStatus ? " (en course)" : " (libre)"}`;
      marker.unbindTooltip().bindTooltip(label);
    }
    for (const [id, marker] of markers.current) {
      if (!seen.has(id)) {
        marker.remove();
        markers.current.delete(id);
      }
    }
  }, [drivers]);

  return <div className="map" ref={box} role="application" aria-label="Carte des chauffeurs en ligne" />;
}
