import { useState } from "react";
import { KeyboardAvoidingView, Platform, ScrollView, StyleSheet, Text, TextInput, View } from "react-native";

import { call, type Category, type Session } from "./api";
import { Body, Button, Choice, Heading, useTheme } from "./ui";

type Mode = "login" | "rider" | "driver";

export function LoginScreen({ onSession }: { onSession: (session: Session) => void }) {
  const [mode, setMode] = useState<Mode>("login");
  const [form, setForm] = useState({ email: "", name: "", password: "", model: "", plate: "" });
  const [category, setCategory] = useState<Category>("ECO");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  async function submit() {
    setBusy(true);
    setError("");
    const { email, name, password, model, plate } = form;
    try {
      const session = mode === "login"
        ? await call<Session>("POST", "/auth/login", null, { email, password })
        : await call<Session>("POST", "/auth/register", null, {
            email, name, password, ...(mode === "driver" && { vehicle: { category, model, plate } }),
          });
      if (session.account.role === "ADMIN") throw new Error("Utilise le site d'administration avec ce compte.");
      onSession(session);
    } catch (e) {
      setError((e as Error).message);
      setBusy(false);
    }
  }

  const field = (key: keyof typeof form, label: string, options: object = {}) => (
    <Field label={label} value={form[key]} onChange={(value) => setForm((f) => ({ ...f, [key]: value }))} {...options} />
  );
  return (
    <KeyboardAvoidingView style={styles.fill} behavior={Platform.OS === "ios" ? "padding" : undefined}>
      <ScrollView contentContainerStyle={styles.content} keyboardShouldPersistTaps="handled">
        <Heading>{mode === "login" ? "Connexion" : mode === "rider" ? "Compte passager" : "Compte chauffeur"}</Heading>
        {mode !== "login" && field("name", "Prénom", { autoComplete: "given-name" })}
        {field("email", "E-mail", { keyboardType: "email-address", autoCapitalize: "none", autoComplete: "email" })}
        {field("password", mode === "login" ? "Mot de passe" : "Mot de passe (10 caractères minimum)", { secureTextEntry: true })}
        {mode === "driver" && (
          <>
            <View style={styles.group}>
              <Choice title="Éco" selected={category === "ECO"} onPress={() => setCategory("ECO")} />
              <Choice title="Confort" selected={category === "COMFORT"} onPress={() => setCategory("COMFORT")} />
              <Choice title="Van" selected={category === "VAN"} onPress={() => setCategory("VAN")} />
            </View>
            {field("model", "Modèle de la voiture")}
            {field("plate", "Plaque", { autoCapitalize: "characters" })}
          </>
        )}
        {error !== "" && <Body tone="bad">{error}</Body>}
        <Button label={mode === "login" ? "Se connecter" : "Créer le compte"} disabled={busy} onPress={() => void submit()} />
        {mode !== "login" && <Button plain label="J'ai déjà un compte" onPress={() => setMode("login")} />}
        {mode !== "rider" && <Button plain label="Créer un compte passager" onPress={() => setMode("rider")} />}
        {mode !== "driver" && <Button plain label="Créer un compte chauffeur" onPress={() => setMode("driver")} />}
      </ScrollView>
    </KeyboardAvoidingView>
  );
}

function Field({ label, value, onChange, ...input }: { label: string; value: string; onChange: (value: string) => void }) {
  const t = useTheme();
  return (
    <View style={styles.field}>
      <Text style={[styles.label, { color: t.ink }]}>{label}</Text>
      <TextInput
        accessibilityLabel={label}
        value={value}
        onChangeText={onChange}
        style={[styles.input, { color: t.ink, borderColor: t.line, backgroundColor: t.panel }]}
        {...input}
      />
    </View>
  );
}

const styles = StyleSheet.create({
  fill: { flex: 1 },
  content: { padding: 20, gap: 14, width: "100%", maxWidth: 480, alignSelf: "center" },
  group: { gap: 8 },
  field: { gap: 5 },
  label: { fontSize: 15, fontWeight: "600" },
  input: { borderWidth: 1, borderRadius: 10, padding: 13, fontSize: 16 },
});
