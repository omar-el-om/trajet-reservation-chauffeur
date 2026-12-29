"""Fait rouler des chauffeurs (et, si demandé, des passagers) fictifs dans Paris.

    pip install -r simulator/requirements.txt
    python simulator/simulate.py --drivers 15 --riders 4

Tout passe par l'API publique, comme de vrais téléphones. Ctrl+C pour arrêter.
"""

import argparse
import asyncio
import contextlib
import math
import random
import uuid

import httpx

PLACES = {
    "Louvre": (48.8606, 2.3376), "Tour Eiffel": (48.8584, 2.2945),
    "Gare du Nord": (48.8809, 2.3553), "Bastille": (48.8532, 2.3692),
    "Montparnasse": (48.8421, 2.3219), "République": (48.8675, 2.3638),
    "Opéra": (48.8719, 2.3316), "Nation": (48.8484, 2.3959),
    "Place d'Italie": (48.8310, 2.3557), "Arc de Triomphe": (48.8738, 2.2950),
}
VEHICLES = {
    "ECO": ["Citadine hybride", "Compacte électrique"],
    "COMFORT": ["Berline électrique", "Berline hybride"],
    "VAN": ["Van 7 places"],
}
FIRST_NAMES = ["Adam", "Inès", "Yanis", "Chloé", "Mehdi", "Louise", "Karim", "Emma", "Hugo", "Sofia"]
STEP_S = 2.0

Point = tuple[float, float]


def meters(a: Point, b: Point) -> float:
    dy = (b[0] - a[0]) * 111_195
    dx = (b[1] - a[1]) * 111_195 * math.cos(math.radians(a[0]))
    return math.hypot(dx, dy)


def advance(a: Point, b: Point, step: float) -> Point:
    distance = meters(a, b)
    if distance <= step:
        return b
    ratio = step / distance
    return a[0] + (b[0] - a[0]) * ratio, a[1] + (b[1] - a[1]) * ratio


def as_point(p: dict) -> Point:
    return p["lat"], p["lng"]


def place(name: str) -> dict:
    lat, lng = PLACES[name]
    return {"lat": lat, "lng": lng}


class Person:
    def __init__(self, base: str) -> None:
        self.http = httpx.AsyncClient(base_url=base, timeout=15)

    async def register(self, vehicle: dict | None = None) -> None:
        body = {"email": f"simulation-{uuid.uuid4().hex}@example.com", "name": random.choice(FIRST_NAMES),
                "password": uuid.uuid4().hex}
        if vehicle:
            body["vehicle"] = vehicle
        while True:
            answer = await self.http.post("/api/auth/register", json=body)
            if answer.status_code != 409:  # 409 : trop d'inscriptions par minute, on patiente
                break
            await asyncio.sleep(10)
        answer.raise_for_status()
        self.http.headers["Authorization"] = f"Bearer {answer.json()['token']}"

    async def act(self, method: str, path: str, body: dict | None = None) -> dict | list | None:
        """Renvoie None si le serveur refuse : l'état a pu changer entre-temps."""
        answer = await self.http.request(method, path, json=body)
        if answer.status_code == 409:
            return None
        answer.raise_for_status()
        return answer.json() if answer.content else None


async def drive(base: str, speed: float) -> None:
    category = random.choices(["ECO", "COMFORT", "VAN"], [6, 3, 1])[0]
    plate = f"{random.choice('ABCDEFG')}{random.choice('HJKLM')}-{random.randint(100, 999)}-{uuid.uuid4().hex[:4]}"
    person = Person(base)
    await person.register({"category": category, "model": random.choice(VEHICLES[category]), "plate": plate})
    await person.act("PUT", "/api/driver/online", {"online": True})
    here = random.choice(list(PLACES.values()))
    here = here[0] + random.uniform(-0.01, 0.01), here[1] + random.uniform(-0.015, 0.015)
    target = random.choice(list(PLACES.values()))
    step = speed * STEP_S
    while True:
        with contextlib.suppress(httpx.TransportError):  # serveur qui redémarre
            await person.act("PUT", "/api/driver/position", {"lat": here[0], "lng": here[1]})
            ride = (await person.act("GET", "/api/driver/rides/current") or {}).get("ride")
            action = None
            if ride is None:
                if here == target:
                    target = random.choice(list(PLACES.values()))
                here = advance(here, target, step / 2)
            elif ride["status"] == "OFFERED":
                action = "accept" if random.random() < 0.9 else "decline"
            elif ride["status"] == "ACCEPTED":
                here = advance(here, as_point(ride["pickup"]), step)
                action = "arrive" if here == as_point(ride["pickup"]) else None
            elif ride["status"] == "ARRIVED":
                action = "start"
            elif ride["status"] == "IN_PROGRESS":
                here = advance(here, as_point(ride["dropoff"]), step)
                action = "complete" if here == as_point(ride["dropoff"]) else None
            if action:
                await person.act("POST", f"/api/driver/rides/{ride['id']}/{action}")
        await asyncio.sleep(STEP_S)


async def travel(base: str) -> None:
    person = Person(base)
    await person.register()
    while True:
        await asyncio.sleep(random.uniform(2, 15))
        with contextlib.suppress(httpx.TransportError):
            start, end = random.sample(list(PLACES), 2)
            quote = await person.act("POST", "/api/rider/quotes", {"pickup": place(start), "dropoff": place(end)})
            available = [o["category"] for o in quote["options"] if o["pickupSeconds"] is not None]
            if not available:
                continue
            ride = await person.act("POST", "/api/rider/rides", {
                "quoteId": quote["id"], "category": random.choice(available),
                "pickupLabel": start, "dropoffLabel": end})
            while ride and (await person.act("GET", "/api/rider/rides/current") or {}).get("ride"):
                await asyncio.sleep(3)
            history = await person.act("GET", "/api/rider/rides")
            if history and history[0]["status"] == "COMPLETED" and history[0]["rating"] is None:
                await person.act("POST", f"/api/rider/rides/{history[0]['id']}/rating",
                                 {"stars": random.choices([3, 4, 5], [1, 3, 6])[0]})


async def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--api", default="http://localhost:8080")
    parser.add_argument("--drivers", type=int, default=9)
    parser.add_argument("--riders", type=int, default=0)
    parser.add_argument("--speed", type=float, default=40, help="mètres par seconde (accéléré par défaut)")
    args = parser.parse_args()
    print(f"{args.drivers} chauffeurs et {args.riders} passagers. Ctrl+C pour arrêter.")
    async with asyncio.TaskGroup() as group:
        for _ in range(args.drivers):
            group.create_task(drive(args.api, args.speed))
        for _ in range(args.riders):
            group.create_task(travel(args.api))


if __name__ == "__main__":
    with contextlib.suppress(KeyboardInterrupt):
        asyncio.run(main())
