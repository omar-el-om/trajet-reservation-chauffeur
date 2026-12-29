import { StatusBar } from "expo-status-bar";
import { useCallback, useEffect, useState } from "react";
import { Pressable, StyleSheet, Text, View } from "react-native";
import { SafeAreaProvider, SafeAreaView } from "react-native-safe-area-context";

import { ApiError, call, type Account, type Session } from "./src/api";
import { DriverScreen } from "./src/DriverScreen";
import { LoginScreen } from "./src/LoginScreen";
import { RiderScreen } from "./src/RiderScreen";
import { loadSession, saveSession } from "./src/session";
import { useTheme } from "./src/ui";

export default function App() {
  return (
    <SafeAreaProvider>
      <Root />
    </SafeAreaProvider>
  );
}

function Root() {
  const theme = useTheme();
  // undefined : lecture du trousseau en cours.
  const [session, setSession] = useState<Session | null | undefined>(undefined);

  const change = useCallback((next: Session | null) => {
    setSession(next);
    void saveSession(next).catch(() => undefined);
  }, []);

  useEffect(() => {
    void (async () => {
      const saved = await loadSession();
      if (saved) {
        try {
          await call<Account>("GET", "/me", saved.token);
        } catch (e) {
          // Session expirée : reconnexion. Sans réseau, on garde la session.
          if (e instanceof ApiError && e.status === 401) return change(null);
        }
      }
      setSession(saved);
    })();
  }, [change]);

  async function signOut() {
    if (session) await call("POST", "/auth/logout", session.token).catch(() => undefined);
    change(null);
  }

  return (
    <SafeAreaView style={[styles.fill, { backgroundColor: theme.bg }]}>
      <StatusBar style="auto" />
      <View style={[styles.bar, { borderColor: theme.line }]}>
        <Text style={[styles.brand, { color: theme.ink }]}>Trajet</Text>
        {session && (
          <Pressable accessibilityRole="button" hitSlop={10} onPress={() => void signOut()}>
            <Text style={{ color: theme.ink }}>Se déconnecter</Text>
          </Pressable>
        )}
      </View>
      {session === null && <LoginScreen onSession={change} />}
      {session?.account.role === "RIDER" && <RiderScreen key={session.token} token={session.token} />}
      {session?.account.role === "DRIVER" && <DriverScreen key={session.token} token={session.token} />}
    </SafeAreaView>
  );
}

const styles = StyleSheet.create({
  fill: { flex: 1 },
  bar: { flexDirection: "row", justifyContent: "space-between", alignItems: "center", paddingHorizontal: 18, paddingVertical: 12, borderBottomWidth: 1 },
  brand: { fontSize: 20, fontWeight: "700" },
});
