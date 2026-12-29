# API

Toutes les adresses commencent par `/api`. Sauf l'inscription et la connexion, elles demandent
l'en-tête `Authorization: Bearer <jeton>`. Une erreur a toujours la forme `{"error": "message"}`.

| Méthode | Adresse | Rôle |
|---|---|---|
| POST | `/auth/register` | Inscription. Avec `vehicle`, compte chauffeur |
| POST | `/auth/login`, `/auth/logout` | Connexion, déconnexion |
| GET | `/me` | Compte connecté |

## Passager

| Méthode | Adresse | Rôle |
|---|---|---|
| POST | `/rider/quotes` | Prix des trois catégories |
| GET | `/rider/drivers?lat=&lng=&category=` | Chauffeurs libres à proximité |
| POST | `/rider/rides` | Commande : `quoteId`, `category`, `preferredDriver` facultatif |
| GET | `/rider/rides/current`, `/rider/rides` | Trajet en cours, historique |
| POST | `/rider/rides/{id}/cancel` | Annule |
| POST | `/rider/rides/{id}/rating` | Note de 1 à 5 : `{"stars": 5}` |

Un chauffeur demandé est prioritaire. S'il n'est plus libre, le plus proche est proposé.

## Chauffeur

| Méthode | Adresse | Rôle |
|---|---|---|
| GET | `/driver/state` | Voiture, note, en ligne ou non |
| PUT | `/driver/online` | `{"online": true}` |
| PUT | `/driver/position` | `{"lat": 48.86, "lng": 2.33}` |
| GET | `/driver/rides/current`, `/driver/rides` | Trajet en cours, historique |
| POST | `/driver/rides/{id}/{action}` | `accept`, `decline`, `arrive`, `start`, `complete` |

## Administrateur

`GET /admin/overview` : chauffeurs en ligne, derniers trajets et chiffres du jour.

## Direct

WebSocket sur `/ws`. Le premier message envoyé est `{"token": "..."}`. Le serveur répond
`{"type": "ready"}`, puis envoie :

| `type` | Signification |
|---|---|
| `ride` | Le trajet a changé |
| `lost` | Le trajet n'est plus attribué à ce chauffeur |
| `position` | Nouvelle position du chauffeur |
| `ping` | Maintien de la connexion |
