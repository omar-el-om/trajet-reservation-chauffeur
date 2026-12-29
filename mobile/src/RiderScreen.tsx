import { useState } from "react";
import { Pressable, ScrollView, StyleSheet, Text, View } from "react-native";

import { ApiError, call, type Category, type NearbyDriver, type Point, type Quote, type Ride } from "./api";
import { Map } from "./map/Map";
import { PLACES, type Place } from "./places";
import { Body, Button, Choice, euros, Heading, minutes, useTheme } from "./ui";
import { useRide } from "./useRide";

const CATEGORY: Record<Category, string> = { ECO: "Éco", COMFORT: "Confort", VAN: "Van" };
const CANCELLABLE = ["PAYMENT", "SEARCHING", "OFFERED", "ACCEPTED", "ARRIVED"];
const FINISHED = ["COMPLETED", "CANCELLED", "NO_DRIVER"];

export function RiderScreen({ token }: { token: string }) {
  const { ride, driverPosition, refresh, dismiss } = useRide(token, "/rider");
  const [pickup, setPickup] = useState<Place | null>(null);
  const [dropoff, setDropoff] = useState<Place | null>(null);
  const [quote, setQuote] = useState<Quote | null>(null);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  async function act(work: () => Promise<void>) {
    setBusy(true);
    setError("");
    try {
      await work();
    } catch (e) {
      setError((e as Error).message);
      if (e instanceof ApiError && e.status === 409) await refresh(); // l'état a changé ailleurs
    } finally {
      setBusy(false);
    }
  }

  function pick(place: Place) {
    setQuote(null);
    setError("");
    if (!pickup || dropoff) {
      setPickup(place);
      setDropoff(null);
    } else if (place.label !== pickup.label) {
      setDropoff(place);
      void act(async () => setQuote(await call<Quote>("POST", "/rider/quotes", token, { pickup: point(pickup), dropoff: point(place) })));
    }
  }
  function reset() {
    setPickup(null);
    setDropoff(null);
    setQuote(null);
    setError("");
  }

  const from = ride?.pickup ?? pickup;
  const to = ride?.dropoff ?? dropoff;
  return (
    <View style={styles.fill}>
      <View style={styles.map}>
        <Map
          pickup={from} dropoff={to} car={ride && !FINISHED.includes(ride.status) ? driverPosition : null}
          onPick={ride ? undefined : (p) => pick({ ...p, label: "Point sur la carte" + (pickup && !dropoff ? " (arrivée)" : "") })}
        />
      </View>
      <ScrollView style={styles.fill} contentContainerStyle={styles.sheet}>
        {error !== "" && <Body tone="bad">{error}</Body>}
        {ride ? (
          <RideCard
            ride={ride} busy={busy}
            onCancel={() => void act(async () => {
              await call("POST", `/rider/rides/${ride.id}/cancel`, token);
              await refresh();
            })}
            onRate={(stars) => void act(async () => {
              await call("POST", `/rider/rides/${ride.id}/rating`, token, { stars });
              await refresh();
            })}
            onDone={() => {
              dismiss();
              reset();
            }}
          />
        ) : quote && pickup && dropoff ? (
          <Options
            quote={quote} pickup={pickup} dropoff={dropoff} token={token} busy={busy} onBack={reset}
            onOrder={(category, driver) => void act(async () => {
              await call<Ride>("POST", "/rider/rides", token, {
                quoteId: quote.id, category, preferredDriver: driver, pickupLabel: pickup.label, dropoffLabel: dropoff.label });
              await refresh();
              setQuote(null);
            })}
          />
        ) : (
          <>
            <Heading>{pickup ? "Où vas-tu ?" : "D'où pars-tu ?"}</Heading>
            <Body tone="muted">{pickup ? `Départ : ${pickup.label}. ` : ""}Choisis un lieu ou touche la carte.</Body>
            <View style={styles.places}>
              {PLACES.filter((p) => p.label !== pickup?.label).map((p) => <Chip key={p.label} label={p.label} onPress={() => pick(p)} />)}
            </View>
            {pickup && <Button plain label="Changer le départ" onPress={reset} />}
          </>
        )}
      </ScrollView>
    </View>
  );
}

const point = ({ lat, lng }: Point): Point => ({ lat, lng });

function Options({ quote, pickup, dropoff, token, busy, onBack, onOrder }: {
  quote: Quote; pickup: Place; dropoff: Place; token: string; busy: boolean;
  onBack: () => void; onOrder: (category: Category, driver: string | null) => void;
}) {
  const [category, setCategory] = useState<Category>(quote.options.find((o) => o.pickupSeconds !== null)?.category ?? "ECO");
  const [drivers, setDrivers] = useState<NearbyDriver[] | null>(null);
  const [driver, setDriver] = useState<string | null>(null);

  function select(next: Category) {
    setCategory(next);
    setDrivers(null);
    setDriver(null);
  }
  async function showDrivers() {
    const query = `lat=${pickup.lat}&lng=${pickup.lng}&category=${category}`;
    setDrivers(await call<NearbyDriver[]>("GET", `/rider/drivers?${query}`, token).catch(() => []));
  }
  const price = quote.options.find((o) => o.category === category)?.priceCents ?? 0;
  return (
    <>
      <Heading>{pickup.label} vers {dropoff.label}</Heading>
      <Body tone="muted">{(quote.distanceMeters / 1000).toFixed(1).replace(".", ",")} km, environ {minutes(quote.durationSeconds)}</Body>
      {quote.options.map((o) => (
        <Choice
          key={o.category} title={CATEGORY[o.category]} side={euros(o.priceCents)} selected={o.category === category}
          detail={`${o.seats} places, ${o.pickupSeconds === null ? "aucune voiture proche" : `arrive dans ${minutes(o.pickupSeconds)}`}`}
          onPress={() => select(o.category)}
        />
      ))}
      {drivers === null ? (
        <Button plain label="Choisir mon chauffeur" onPress={() => void showDrivers()} />
      ) : drivers.length === 0 ? (
        <Body tone="muted">Aucun chauffeur libre à proximité dans cette catégorie.</Body>
      ) : (
        <>
          <Heading>Chauffeur</Heading>
          <Choice title="Le plus proche" selected={driver === null} onPress={() => setDriver(null)} />
          {drivers.map((d) => (
            <Choice
              key={d.id} title={d.name} side={d.rating === null ? "Nouveau" : `${d.rating.toFixed(1).replace(".", ",")} / 5`}
              detail={`${d.vehicle}, à ${minutes(d.pickupSeconds)}`} selected={driver === d.id} onPress={() => setDriver(d.id)}
            />
          ))}
        </>
      )}
      <Button label={`Commander pour ${euros(price)}`} disabled={busy} onPress={() => onOrder(category, driver)} />
      <Button plain label="Changer de trajet" disabled={busy} onPress={onBack} />
    </>
  );
}

function RideCard({ ride, busy, onCancel, onRate, onDone }: {
  ride: Ride; busy: boolean; onCancel: () => void; onRate: (stars: number) => void; onDone: () => void;
}) {
  const name = ride.driver?.name ?? "Ton chauffeur";
  const title: Record<Ride["status"], string> = {
    PAYMENT: "Vérification du paiement", SEARCHING: "Recherche d'un chauffeur", OFFERED: "Recherche d'un chauffeur",
    ACCEPTED: `${name} arrive`, ARRIVED: `${name} est là`, IN_PROGRESS: `En route vers ${ride.dropoffLabel}`,
    COMPLETED: "Tu es arrivé", CANCELLED: "Trajet annulé", NO_DRIVER: "Aucun chauffeur disponible",
  };
  const assigned = ride.driver && ["ACCEPTED", "ARRIVED", "IN_PROGRESS"].includes(ride.status);
  return (
    <>
      <View accessibilityLiveRegion="polite"><Heading>{title[ride.status]}</Heading></View>
      <Body tone="muted">{ride.pickupLabel} vers {ride.dropoffLabel}, {CATEGORY[ride.category]}, {euros(ride.priceCents)}</Body>
      {assigned && ride.driver && <Body>{ride.driver.vehicle}, plaque {ride.driver.plate}</Body>}
      {(ride.status === "CANCELLED" || ride.status === "NO_DRIVER") && <Body>Rien n&apos;a été prélevé.</Body>}
      {ride.status === "COMPLETED" && (ride.rating === null ? (
        <>
          <Body>Quelle note donnes-tu à {name} ?</Body>
          <View style={styles.stars}>
            {[1, 2, 3, 4, 5].map((n) => <View key={n} style={styles.star}><Button plain label={String(n)} disabled={busy} onPress={() => onRate(n)} /></View>)}
          </View>
        </>
      ) : <Body tone="good">Merci pour ta note de {ride.rating} sur 5.</Body>)}
      {CANCELLABLE.includes(ride.status) && <Button plain label="Annuler le trajet" disabled={busy} onPress={onCancel} />}
      {FINISHED.includes(ride.status) && <Button label="Nouveau trajet" onPress={onDone} />}
    </>
  );
}

function Chip({ label, onPress }: { label: string; onPress: () => void }) {
  const t = useTheme();
  return (
    <Pressable accessibilityRole="button" onPress={onPress} style={[styles.chip, { borderColor: t.line, backgroundColor: t.panel }]}>
      <Text style={{ color: t.ink, fontSize: 16 }}>{label}</Text>
    </Pressable>
  );
}

const styles = StyleSheet.create({
  fill: { flex: 1 },
  map: { height: "38%" },
  sheet: { padding: 18, gap: 12, width: "100%", maxWidth: 560, alignSelf: "center" },
  places: { flexDirection: "row", flexWrap: "wrap", gap: 9 },
  chip: { borderWidth: 1, borderRadius: 10, paddingVertical: 12, paddingHorizontal: 14 },
  stars: { flexDirection: "row", gap: 8 },
  star: { flex: 1 },
});
