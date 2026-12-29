# Architecture

```mermaid
flowchart LR
    P[Passager<br>React Native] --> B[Serveur<br>Spring Boot]
    C[Chauffeur<br>React Native] --> B
    A[Administrateur<br>React] --> B
    S[Simulateur<br>Python] --> B
    B --> D[(PostgreSQL<br>PostGIS)]
    B <--> R[(Redis)]
    B -->|autorise, prélève| T[Stripe, mode test]
    M[Entraînement<br>Python] -.->|coefficients| B
```

## Deux modules Java

| Module | Contenu |
|---|---|
| `core` | Toutes les règles : trajets, recherche de chauffeur, prix, paiements, comptes. Java seul |
| `app` | Spring Boot : adresses HTTP, WebSocket, tâches planifiées, réglages |

`core` ne dépend pas de Spring. Ses tests démarrent donc vite et ne vérifient que les règles.

## États d'un trajet

```mermaid
stateDiagram-v2
    [*] --> PAYMENT
    PAYMENT --> SEARCHING: montant bloqué
    PAYMENT --> CANCELLED: carte refusée
    SEARCHING --> OFFERED: chauffeur trouvé
    SEARCHING --> NO_DRIVER: 3 minutes sans succès
    OFFERED --> ACCEPTED
    OFFERED --> SEARCHING: refus ou 20 s sans réponse
    ACCEPTED --> SEARCHING: le chauffeur renonce
    ACCEPTED --> ARRIVED
    ARRIVED --> IN_PROGRESS
    IN_PROGRESS --> COMPLETED
```

Le passager peut annuler jusqu'à l'arrivée du chauffeur comprise. Chaque changement passe par
une seule méthode, `RideService.change` : verrou, contrôle, écriture, puis message en direct.

## Trouver le chauffeur le plus proche

PostGIS trie les chauffeurs libres par distance réelle, grâce à un index spatial. La ligne du
chauffeur choisi est verrouillée avec `FOR UPDATE SKIP LOCKED` : un autre serveur qui cherche
au même moment passe au suivant au lieu d'attendre.

Un index unique partiel garantit en plus qu'un chauffeur n'a qu'un trajet actif. Un test lance
30 demandes pour 10 chauffeurs avec 4 recherches en parallèle, et vérifie qu'aucun chauffeur ne
reçoit deux trajets.

## Paiement

1. À la commande, le montant est **bloqué** sur la carte.
2. À l'arrivée, il est **prélevé**. En cas d'annulation, il est **libéré**.

Le trajet note d'abord ce qu'il reste à faire (`payment_todo`), puis une tâche de fond appelle
Stripe et réessaie jusqu'au succès. Une panne ne fait donc ni oublier un paiement, ni le doubler :
chaque appel porte une clé d'idempotence.

L'appel à Stripe se fait hors transaction. Une réponse lente ne garde aucune ligne verrouillée.

## Prix

Le serveur calcule un devis valable 5 minutes. Le téléphone renvoie seulement son identifiant,
jamais un montant : modifier l'application ne change pas le prix. Les montants sont des entiers,
en centimes.

## Durée estimée

`ml/train.py` apprend une régression sur des trajets **simulés**, selon la distance, l'heure et le
week-end. L'erreur moyenne est de 2,0 min, contre 4,2 min avec une vitesse fixe. Java lit les
coefficients et fait le calcul : pas de deuxième service à exploiter.

## Direct

Le passager et le chauffeur sont souvent reliés à deux serveurs différents. Chaque message passe
par Redis, et chaque serveur le transmet à ses téléphones.

Un message sert de signal : le téléphone relit alors l'état. Il le relit aussi toutes les
10 secondes, donc un message perdu ne laisse pas l'écran faux.

## Limites connues

- La distance est estimée : ligne droite x 1,3. Un vrai service utiliserait un moteur d'itinéraires.
- La position du chauffeur n'est envoyée que si l'application est ouverte.
- La carte bancaire est une carte de test de Stripe. L'application ne demande aucune vraie carte.
- Une position envoyée par un chauffeur est crue sur parole.
- La confirmation de l'adresse e-mail et l'oubli du mot de passe ne sont pas gérés.
