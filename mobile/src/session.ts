import * as SecureStore from "expo-secure-store";
import { Platform } from "react-native";

import type { Session } from "./api";

const KEY = "trajet.session";

/** Trousseau chiffré du téléphone. Sur le web, la session dure le temps de l'onglet. */
export async function loadSession(): Promise<Session | null> {
  try {
    const raw = Platform.OS === "web" ? sessionStorage.getItem(KEY) : await SecureStore.getItemAsync(KEY);
    return raw ? (JSON.parse(raw) as Session) : null;
  } catch {
    return null;
  }
}

export async function saveSession(session: Session | null): Promise<void> {
  const raw = session && JSON.stringify(session);
  if (Platform.OS === "web") {
    if (raw) sessionStorage.setItem(KEY, raw);
    else sessionStorage.removeItem(KEY);
  } else if (raw) {
    await SecureStore.setItemAsync(KEY, raw);
  } else {
    await SecureStore.deleteItemAsync(KEY);
  }
}
