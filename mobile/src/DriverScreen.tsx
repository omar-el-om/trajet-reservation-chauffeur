import * as Location from "expo-location";
import { useCallback, useEffect, useState } from "react";
import { ScrollView, StyleSheet, View } from "react-native";

import { ApiError, call, type DriverState, type Point, type Ride } from "./api";
import { Map } from "./map/Map";
import { Body, Button, euros, Heading, minutes } from "./ui";
import { useRide } from "./useRide";

const SEND_EVERY_MS = 4000;

export function DriverScreen({ token }: { token: string }) {
  const { ride, refresh, dismiss } = useRide(token, "/driver");
  const [state, setState] = useState<DriverState | null>(null);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const onLocationError = useCallback((message: string) => setError(message), []);
  const position = usePosition(token, state?.online ?? false, onLocationError);

  const act = useCallback(async (work: () => Promise<void>) => {
    setBusy(true);
    setError("");
    try {
      await work();
    } catch (e) {
      setError((e as Error).message);
      if (e instanceof ApiError && e.status === 409) await refresh();
    } finally {
      setBusy(false);
    }
  }, [refresh]);

  useEffect(() => {
    void act(async () => setState(await call<DriverState>("GET", "/driver/state", token)));
  }, [act, token]);

  const move = (action: string) => void act(async () => {
    await call("POST", `/driver/rides/${ride?.id}/${action}`, token);
    if (action === "decline") dismiss();
    await refresh();
  });
  // Un trajet perdu (annulé, expiré) reste dans l'historique avec un autre état.
  const active = ride && ["OFFERED", "ACCEPTED", "ARRIVED", "IN_PROGRESS"].includes(ride.status) ? ride : null;
  return (
    <View style={styles.fill}>
      <View style={styles.map}><Map pickup={active?.pickup ?? null} dropoff={active?.dropoff ?? null} car={position} /></View>
      <ScrollView style={styles.fill} contentContainerStyle={styles.sheet}>
        {error !== "" && <Body tone="bad">{error}</Body>}
        {active ? <Active ride={active} busy={busy} onAction={move} /> : (
          <>
            {ride?.status === "COMPLETED" && <Body tone="good">Trajet terminé : {euros(ride.priceCents)}.</Body>}
            {ride?.status === "CANCELLED" && <Body>Le passager a annulé.</Body>}
            <Heading>{!state ? "Chargement…" : state.online ? "En attente d'une course" : "Tu es hors ligne"}</Heading>
            {state && (
              <>
                <Body tone="muted">
                  {state.vehicle}, plaque {state.plate}{state.rating !== null && `, note ${state.rating.toFixed(1).replace(".", ",")} sur 5`}
                </Body>
                <Button
                  label={state.online ? "Passer hors ligne" : "Passer en ligne"} plain={state.online} disabled={busy}
                  onPress={() => void act(async () => {
                    dismiss();
                    setState(await call<DriverState>("PUT", "/driver/online", token, { online: !state.online }));
                  })}
                />
              </>
            )}
          </>
        )}
      </ScrollView>
    </View>
  );
}

function Active({ ride, busy, onAction }: { ride: Ride; busy: boolean; onAction: (action: string) => void }) {
  const summary = `${(ride.distanceMeters / 1000).toFixed(1).replace(".", ",")} km, ${minutes(ride.durationSeconds)}, ${euros(ride.priceCents)}`;
  if (ride.status === "OFFERED") {
    return (
      <>
        <Heading>Nouvelle course</Heading>
        <Body>{ride.pickupLabel} vers {ride.dropoffLabel}</Body>
        <Body tone="muted">{summary}</Body>
        <Countdown until={ride.offerExpiresAt} />
        <Button label="Accepter" disabled={busy} onPress={() => onAction("accept")} />
        <Button plain label="Refuser" disabled={busy} onPress={() => onAction("decline")} />
      </>
    );
  }
  const [title, label, action] =
    ride.status === "ACCEPTED" ? [`Va chercher ${ride.riderName}, ${ride.pickupLabel}`, "Je suis arrivé", "arrive"]
    : ride.status === "ARRIVED" ? [`Attends ${ride.riderName}`, "Démarrer la course", "start"]
    : [`Direction ${ride.dropoffLabel}`, "Terminer la course", "complete"];
  return (
    <>
      <Heading>{title}</Heading>
      <Body tone="muted">{summary}</Body>
      <Button label={label!} disabled={busy} onPress={() => onAction(action!)} />
      {ride.status === "ACCEPTED" && <Button plain label="Renoncer à la course" disabled={busy} onPress={() => onAction("decline")} />}
    </>
  );
}

function Countdown({ until }: { until: string | null }) {
  const [now, setNow] = useState(Date.now);
  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), 500);
    return () => clearInterval(timer);
  }, []);
  const left = until ? Math.max(0, Math.ceil((Date.parse(until) - now) / 1000)) : 0;
  return <Body>{left > 0 ? `Encore ${left} s pour répondre` : "Proposition expirée"}</Body>;
}

/** Suit la position tant que le chauffeur est en ligne, et l'envoie toutes les 4 secondes. */
function usePosition(token: string, online: boolean, onError: (message: string) => void): Point | null {
  const [position, setPosition] = useState<Point | null>(null);
  useEffect(() => {
    if (!online) {
      setPosition(null);
      return;
    }
    let stopped = false;
    let latest: Point | null = null;
    let subscription: Location.LocationSubscription | undefined;

    void (async () => {
      const permission = await Location.requestForegroundPermissionsAsync();
      if (!permission.granted) return onError("Autorise la position pour recevoir des courses.");
      const created = await Location.watchPositionAsync(
        { accuracy: Location.Accuracy.High, timeInterval: 2000, distanceInterval: 5 },
        ({ coords }) => {
          latest = { lat: coords.latitude, lng: coords.longitude };
          setPosition(latest);
        });
      if (stopped) created.remove();
      else subscription = created;
    })().catch(() => onError("Position indisponible. Active la localisation du téléphone."));

    // Envoi régulier même à l'arrêt : le serveur écarte les positions trop anciennes.
    const timer = setInterval(() => {
      if (latest) call("PUT", "/driver/position", token, latest).catch(() => undefined);
    }, SEND_EVERY_MS);
    return () => {
      stopped = true;
      clearInterval(timer);
      subscription?.remove();
    };
  }, [token, online, onError]);
  return position;
}

const styles = StyleSheet.create({
  fill: { flex: 1 },
  map: { height: "42%" },
  sheet: { padding: 18, gap: 12, width: "100%", maxWidth: 560, alignSelf: "center" },
});
