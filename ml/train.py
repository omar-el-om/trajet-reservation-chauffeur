"""Apprend la durée d'un trajet, puis écrit les coefficients lus par Java.

    python ml/train.py

Les trajets d'entraînement sont SIMULÉS : ils suivent des règles de circulation
plausibles, avec du hasard. Le modèle montre la méthode, pas la vraie circulation
de Paris. Avec de vrais trajets, seule la fonction `simulate` changerait.
"""

from pathlib import Path

import numpy as np
from sklearn.linear_model import Ridge
from sklearn.metrics import mean_absolute_error
from sklearn.model_selection import train_test_split

OUTPUT = Path(__file__).parents[1] / "backend/core/src/main/resources/eta/model.properties"
# Vitesse relative selon l'heure : bouchons vers 8-9 h et 17-19 h, fluide la nuit.
SPEED = np.array([1.5, 1.55, 1.6, 1.6, 1.55, 1.4, 1.15, 0.85, 0.7, 0.8, 0.95, 0.97,
                  0.93, 0.95, 0.95, 0.9, 0.8, 0.68, 0.66, 0.8, 1.0, 1.15, 1.25, 1.4])


def simulate(n: int, rng: np.random.Generator) -> tuple[np.ndarray, ...]:
    km = np.clip(rng.lognormal(1.5, 0.75, n), 0.3, 60)
    hour = rng.integers(0, 24, n)
    weekend = rng.random(n) < 2 / 7
    # Un long trajet emprunte des voies rapides : la vitesse moyenne augmente.
    speed = 17 * km**0.22 * SPEED[hour] * np.where(weekend, 1.12, 1.0)
    seconds = km / speed * 3600 * rng.lognormal(0, 0.18, n) + rng.uniform(20, 90, n)
    return km, hour, weekend, seconds


def features(km: np.ndarray, hour: np.ndarray, weekend: np.ndarray) -> np.ndarray:
    return np.column_stack([np.log(km), weekend.astype(float), np.eye(24)[hour]])


def main() -> None:
    km, hour, weekend, seconds = simulate(60_000, np.random.default_rng(2027))
    x, y = features(km, hour, weekend), np.log(seconds)
    x_train, x_test, y_train, y_test = train_test_split(x, y, test_size=0.2, random_state=0)
    model = Ridge(alpha=1.0).fit(x_train, y_train)

    truth = np.exp(y_test)
    error = mean_absolute_error(truth, np.exp(model.predict(x_test)))
    # Référence naïve : une seule vitesse moyenne pour tous les trajets.
    km_test, km_train = np.exp(x_test[:, 0]), np.exp(x_train[:, 0])
    pace = np.exp(y_train).sum() / km_train.sum()
    naive = mean_absolute_error(truth, km_test * pace)
    print(f"Erreur moyenne : {error / 60:.1f} min, contre {naive / 60:.1f} min pour une vitesse fixe")

    names = ["log_km", "weekend", *(f"hour_{h}" for h in range(24))]
    lines = ["# Fichier produit par ml/train.py, à ne pas modifier à la main.",
             f"intercept={model.intercept_:.6f}"]
    lines += [f"{name}={value:.6f}" for name, value in zip(names, model.coef_, strict=True)]
    OUTPUT.write_text("\n".join(lines) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
