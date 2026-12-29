import { useCallback, useEffect, useState, type FormEvent } from "react";

import { login, overview, Unauthorized, type Overview, type RideStatus } from "./api";
import { FleetMap } from "./FleetMap";

const STATUS: Record<RideStatus, string> = {
  PAYMENT: "Paiement", SEARCHING: "Recherche", OFFERED: "Proposé", ACCEPTED: "Chauffeur en route",
  ARRIVED: "Chauffeur arrivé", IN_PROGRESS: "En course", COMPLETED: "Terminé", CANCELLED: "Annulé", NO_DRIVER: "Sans chauffeur",
};
const CATEGORY = { ECO: "Éco", COMFORT: "Confort", VAN: "Van" };
const KEY = "trajet.admin.token";
const REFRESH_MS = 3000;

const euros = (cents: number) => (cents / 100).toLocaleString("fr-FR", { style: "currency", currency: "EUR" });
const time = (iso: string) => new Date(iso).toLocaleTimeString("fr-FR", { hour: "2-digit", minute: "2-digit" });

export function App() {
  // sessionStorage : la session d'administration s'arrête avec l'onglet.
  const [token, setToken] = useState(() => sessionStorage.getItem(KEY));
  const signOut = useCallback(() => {
    sessionStorage.removeItem(KEY);
    setToken(null);
  }, []);
  if (token) return <Dashboard token={token} onSignOut={signOut} />;
  return <Login onDone={(t) => {
    sessionStorage.setItem(KEY, t);
    setToken(t);
  }} />;
}

function Login({ onDone }: { onDone: (token: string) => void }) {
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const data = new FormData(event.currentTarget);
    setBusy(true);
    try {
      onDone(await login(String(data.get("email")), String(data.get("password"))));
    } catch (e) {
      setError((e as Error).message);
      setBusy(false);
    }
  }
  return (
    <main className="login">
      <h1>Trajet, administration</h1>
      <form onSubmit={(e) => void submit(e)}>
        <label>E-mail<input name="email" type="email" autoComplete="username" required /></label>
        <label>Mot de passe<input name="password" type="password" autoComplete="current-password" required /></label>
        {error && <p className="error" role="alert">{error}</p>}
        <button disabled={busy}>Se connecter</button>
      </form>
    </main>
  );
}

function Dashboard({ token, onSignOut }: { token: string; onSignOut: () => void }) {
  const [data, setData] = useState<Overview | null>(null);
  const [error, setError] = useState("");

  useEffect(() => {
    let stopped = false;
    let timer = 0;
    // Le prochain appel part après la réponse : pas d'empilement si le serveur ralentit.
    async function refresh() {
      try {
        const next = await overview(token);
        if (stopped) return;
        setData(next);
        setError("");
      } catch (e) {
        if (stopped) return;
        if (e instanceof Unauthorized) return onSignOut();
        setError(`${(e as Error).message} Nouvel essai en cours.`);
      }
      timer = window.setTimeout(() => void refresh(), REFRESH_MS);
    }
    void refresh();
    return () => {
      stopped = true;
      window.clearTimeout(timer);
    };
  }, [token, onSignOut]);

  return (
    <main>
      <header>
        <h1>Trajet, administration</h1>
        <button className="plain" onClick={onSignOut}>Se déconnecter</button>
      </header>
      {error && <p className="error" role="alert">{error}</p>}
      {!data ? <p>Chargement…</p> : (
        <>
          <dl className="figures">
            <div><dt>Chauffeurs en ligne</dt><dd>{data.driversOnline}</dd></div>
            <div><dt>Trajets en cours</dt><dd>{data.activeRides}</dd></div>
            <div><dt>Terminés aujourd&apos;hui</dt><dd>{data.completedToday}</dd></div>
            <div><dt>Revenus du jour</dt><dd>{euros(data.revenueTodayCents)}</dd></div>
          </dl>
          <section>
            <h2>Chauffeurs</h2>
            <p className="legend"><i className="free" /> Libre <i className="busy" /> En course</p>
            <FleetMap drivers={data.drivers} />
          </section>
          <section>
            <h2>Derniers trajets</h2>
            {data.rides.length === 0 ? <p>Aucun trajet. Lance le simulateur pour en créer.</p> : (
              <div className="scroll">
                <table>
                  <thead>
                    <tr><th>Heure</th><th>Trajet</th><th>Passager</th><th>Chauffeur</th><th>Voiture</th><th className="num">Prix</th><th>État</th></tr>
                  </thead>
                  <tbody>
                    {data.rides.map((r) => (
                      <tr key={r.id}>
                        <td>{time(r.createdAt)}</td>
                        <td>{r.pickupLabel} vers {r.dropoffLabel}</td>
                        <td>{r.riderName}</td>
                        <td>{r.driver?.name ?? "Aucun"}</td>
                        <td>{CATEGORY[r.category]}</td>
                        <td className="num">{euros(r.priceCents)}</td>
                        <td className={`status ${r.status.toLowerCase()}`}>{STATUS[r.status]}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </section>
        </>
      )}
    </main>
  );
}
