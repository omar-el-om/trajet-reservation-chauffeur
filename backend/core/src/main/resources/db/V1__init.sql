CREATE EXTENSION IF NOT EXISTS postgis;

CREATE TABLE account (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    role           TEXT NOT NULL CHECK (role IN ('RIDER', 'DRIVER', 'ADMIN')),
    email          TEXT NOT NULL UNIQUE CHECK (email = lower(email)),
    name           TEXT NOT NULL,
    password_hash  TEXT NOT NULL,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Seule l'empreinte du jeton est gardée : une fuite de la table ne donne aucun accès.
CREATE TABLE session (
    token_hash  BYTEA PRIMARY KEY,
    account_id  UUID NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    expires_at  TIMESTAMPTZ NOT NULL
);

CREATE TABLE driver (
    account_id    UUID PRIMARY KEY REFERENCES account (id) ON DELETE CASCADE,
    category      TEXT NOT NULL CHECK (category IN ('ECO', 'COMFORT', 'VAN')),
    vehicle       TEXT NOT NULL,
    plate         TEXT NOT NULL UNIQUE,
    online        BOOLEAN NOT NULL DEFAULT false,
    position      GEOGRAPHY (POINT, 4326),
    position_at   TIMESTAMPTZ,
    rating_sum    INTEGER NOT NULL DEFAULT 0,
    rating_count  INTEGER NOT NULL DEFAULT 0
);
-- Trouve les chauffeurs proches sans parcourir toute la table.
CREATE INDEX driver_position_idx ON driver USING gist (position) WHERE online;

-- Prix calculé par le serveur et garanti quelques minutes : le téléphone
-- renvoie seulement l'identifiant, jamais un montant.
CREATE TABLE quote (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    rider_id    UUID NOT NULL REFERENCES account (id),
    pickup      GEOGRAPHY (POINT, 4326) NOT NULL,
    dropoff     GEOGRAPHY (POINT, 4326) NOT NULL,
    distance_m  INTEGER NOT NULL,
    duration_s  INTEGER NOT NULL,
    -- Prix en centimes : jamais de nombre à virgule pour de l'argent.
    eco_cents      INTEGER NOT NULL,
    comfort_cents  INTEGER NOT NULL,
    van_cents      INTEGER NOT NULL,
    expires_at  TIMESTAMPTZ NOT NULL
);

CREATE TABLE ride (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    rider_id         UUID NOT NULL REFERENCES account (id),
    driver_id        UUID REFERENCES driver (account_id),
    -- Un devis ne sert qu'une fois : un double appui ne crée pas deux trajets.
    quote_id         UUID NOT NULL UNIQUE REFERENCES quote (id),
    category         TEXT NOT NULL CHECK (category IN ('ECO', 'COMFORT', 'VAN')),
    preferred_driver UUID REFERENCES driver (account_id),
    pickup           GEOGRAPHY (POINT, 4326) NOT NULL,
    dropoff          GEOGRAPHY (POINT, 4326) NOT NULL,
    pickup_label     TEXT NOT NULL,
    dropoff_label    TEXT NOT NULL,
    distance_m       INTEGER NOT NULL,
    duration_s       INTEGER NOT NULL,
    price_cents      INTEGER NOT NULL CHECK (price_cents > 0),
    status           TEXT NOT NULL CHECK (status IN ('PAYMENT', 'SEARCHING', 'OFFERED', 'ACCEPTED',
                         'ARRIVED', 'IN_PROGRESS', 'COMPLETED', 'CANCELLED', 'NO_DRIVER')),
    offer_expires_at TIMESTAMPTZ,
    search_until     TIMESTAMPTZ NOT NULL,
    payment_ref      TEXT,
    -- Ce qu'il reste à faire chez le prestataire de paiement, repris jusqu'au succès.
    payment_todo     TEXT CHECK (payment_todo IN ('CAPTURE', 'RELEASE')),
    payment_retry_at TIMESTAMPTZ,
    rating           INTEGER CHECK (rating BETWEEN 1 AND 5),
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    completed_at     TIMESTAMPTZ,
    CHECK ((status IN ('OFFERED', 'ACCEPTED', 'ARRIVED', 'IN_PROGRESS')) <= (driver_id IS NOT NULL))
);

-- Garanties de la base : un chauffeur et un passager n'ont qu'un trajet actif,
-- même si deux serveurs décident au même moment.
CREATE UNIQUE INDEX ride_one_active_per_driver ON ride (driver_id)
    WHERE status IN ('OFFERED', 'ACCEPTED', 'ARRIVED', 'IN_PROGRESS');
CREATE UNIQUE INDEX ride_one_active_per_rider ON ride (rider_id)
    WHERE status IN ('PAYMENT', 'SEARCHING', 'OFFERED', 'ACCEPTED', 'ARRIVED', 'IN_PROGRESS');
CREATE INDEX ride_waiting_idx ON ride (created_at) WHERE status IN ('PAYMENT', 'SEARCHING', 'OFFERED');
CREATE INDEX ride_payment_idx ON ride (payment_retry_at) WHERE payment_todo IS NOT NULL;
CREATE INDEX ride_rider_idx ON ride (rider_id, created_at DESC);

-- Chauffeurs qui ont refusé ou laissé passer un trajet : on ne le leur repropose pas.
CREATE TABLE ride_refusal (
    ride_id    UUID NOT NULL REFERENCES ride (id) ON DELETE CASCADE,
    driver_id  UUID NOT NULL REFERENCES driver (account_id) ON DELETE CASCADE,
    PRIMARY KEY (ride_id, driver_id)
);
