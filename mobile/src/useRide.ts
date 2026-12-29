import { useCallback, useEffect, useRef, useState } from "react";

import { API_URL, call, type Point, type Ride } from "./api";

type Message =
  | { type: "ready" | "ping" }
  | { type: "ride" | "lost" }
  | { type: "position"; rideId: string; position: Point };

const REFRESH_MS = 10_000;

/**
 * Trajet en cours, tenu à jour.
 *
 * Le direct (WebSocket) sert de signal : on relit alors l'état au serveur. Une relecture toutes
 * les 10 s rattrape un message perdu, donc l'écran finit toujours par être juste.
 */
export function useRide(token: string, base: "/rider" | "/driver") {
  const [ride, setRide] = useState<Ride | null>(null);
  const [driverPosition, setDriverPosition] = useState<Point | null>(null);
  const followed = useRef<string | null>(null);
  const requestNumber = useRef(0);

  const refresh = useCallback(async () => {
    const number = ++requestNumber.current;
    try {
      let { ride: current } = await call<{ ride: Ride | null }>("GET", `${base}/rides/current`, token);
      if (!current && followed.current) {
        // Le trajet suivi vient de se terminer : on montre comment.
        const history = await call<Ride[]>("GET", `${base}/rides`, token);
        current = history.find((r) => r.id === followed.current) ?? null;
      }
      if (number !== requestNumber.current) return; // une réponse plus récente est attendue
      if (current) followed.current = current.id;
      setRide(current);
    } catch {
      // Hors ligne : on garde l'affichage et on réessaie au prochain tour.
    }
  }, [base, token]);

  /** Oublie un trajet terminé, pour revenir à l'écran de départ. */
  const dismiss = useCallback(() => {
    requestNumber.current++;
    followed.current = null;
    setRide(null);
    setDriverPosition(null);
  }, []);

  useEffect(() => {
    let socket: WebSocket | null = null;
    let retry: ReturnType<typeof setTimeout> | undefined;
    let attempts = 0;
    let closed = false;

    function connect() {
      socket = new WebSocket(`${API_URL.replace(/^http/, "ws")}/ws`);
      socket.onopen = () => socket?.send(JSON.stringify({ token }));
      socket.onmessage = (event) => {
        const message = JSON.parse(String(event.data)) as Message;
        if (message.type === "position") {
          if (message.rideId === followed.current) setDriverPosition(message.position);
        } else if (message.type !== "ping") {
          attempts = 0;
          void refresh();
        }
      };
      socket.onclose = () => {
        if (closed) return;
        // Attente croissante et un peu aléatoire : tous les téléphones ne reviennent pas ensemble.
        const delay = Math.min(30_000, 1000 * 2 ** attempts++) * (0.5 + Math.random() / 2);
        retry = setTimeout(connect, delay);
      };
    }
    connect();
    void refresh();
    const timer = setInterval(() => void refresh(), REFRESH_MS);
    return () => {
      closed = true;
      clearTimeout(retry);
      clearInterval(timer);
      socket?.close();
    };
  }, [token, refresh]);

  return { ride, driverPosition: driverPosition ?? ride?.driver?.position ?? null, refresh, dismiss };
}
