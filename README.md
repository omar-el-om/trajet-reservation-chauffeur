# Trajet

[![CI](https://github.com/omar-el-om/trajet-reservation-chauffeur/actions/workflows/ci.yml/badge.svg)](https://github.com/omar-el-om/trajet-reservation-chauffeur/actions/workflows/ci.yml)

Application de réservation de trajets avec chauffeur : choisir sa voiture et son chauffeur,
suivre son arrivée en direct, payer et noter. Projet personnel, avec des données fictives.

![Passager : choix de la voiture, chauffeur en approche. Chauffeur : nouvelle course](docs/images/mobile.png)

*Captures de la version web, avec un plan simplifié. Sur le téléphone, une vraie carte s'affiche.*

## Ce que fait le projet

- **Passager** : prix garanti avant de commander, trois catégories, choix du chauffeur, suivi en
  direct, annulation, note.
- **Chauffeur** : propositions à accepter en 20 secondes, étapes de la course, note moyenne.
- **Administrateur** : site avec la carte des chauffeurs, les trajets et les revenus du jour.
- **Recherche du chauffeur libre le plus proche**, sans jamais donner deux trajets au même.
- **Paiement** bloqué à la commande et prélevé à l'arrivée, avec Stripe en mode test.

![Site administrateur](docs/images/admin.png)

## Démarrage

Il faut [Docker Desktop](https://www.docker.com/products/docker-desktop/).

```bash
cp .env.example .env                                      # puis change les valeurs
docker compose --profile simulation up --build -d
```

La première construction télécharge les bibliothèques Java et prend quelques minutes.

| Adresse | Contenu |
|---|---|
| <http://localhost:8090> | Site administrateur, avec l'e-mail et le mot de passe de `.env` |
| `http://localhost:8080` | API |

Le simulateur ajoute 15 chauffeurs et 4 passagers fictifs dans Paris. Pour ne garder que des
chauffeurs : `docker compose run --rm simulator --drivers 15`.

### Application mobile

Il faut [Node.js 22](https://nodejs.org) et Expo Go sur le téléphone, relié au même Wi-Fi.

```bash
cd mobile
cp .env.example .env    # mets l'adresse IP de ton ordinateur
npm install
npm start               # scanne le QR code
```

Pour essayer sans téléphone : `npm run web`, après avoir ajouté
`ALLOWED_ORIGINS: http://localhost:8081` aux variables du service `backend`.

## Technologies

| Partie | Outils |
|---|---|
| Serveur | Java 21, Spring Boot 3.5, PostgreSQL 16, PostGIS, Redis 7, WebSocket |
| Mobile | React Native (Expo), TypeScript |
| Administration | React, TypeScript, Leaflet, HTML, CSS |
| Durée estimée, simulateur | Python, scikit-learn, httpx |
| Exploitation | Docker, Nginx, GitHub Actions |

## Organisation

```text
backend/core/     règles métier, Java seul
backend/app/      Spring Boot : HTTP, WebSocket, tâches
mobile/           application passager et chauffeur
admin/            site administrateur
ml/               apprentissage de la durée des trajets
simulator/        chauffeurs et passagers fictifs
```

## Tests

```bash
docker run -d --name trajet-test-pg -p 5434:5432 -e POSTGRES_USER=trajet \
  -e POSTGRES_PASSWORD=trajet -e POSTGRES_DB=trajet_test postgis/postgis:16-3.4
cd backend
TEST_DATABASE_URL="jdbc:postgresql://localhost:5434/trajet_test?user=trajet&password=trajet" mvn verify
```

Cette commande lance les 22 tests du module `core`. Le test qui démarre toute l'application
s'ajoute si `DATABASE_URL` et `REDIS_HOST` désignent une autre base PostGIS et un Redis, comme dans
[la CI](.github/workflows/ci.yml).

## Documentation

- [Architecture](docs/architecture.md)
- [API](docs/api.md)

## Licence

[MIT](LICENSE)
