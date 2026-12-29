import type { ReactNode } from "react";
import { Pressable, StyleSheet, Text, useColorScheme, View } from "react-native";

const light = {
  bg: "#f5f6f8", panel: "#ffffff", ink: "#1c2b4a", muted: "#5c6880", line: "#dbe0ea",
  action: "#1c2b4a", actionInk: "#ffffff", good: "#15803d", bad: "#b42318",
};
export type Theme = typeof light;
const dark: Theme = {
  bg: "#11182a", panel: "#1a2338", ink: "#e8ecf6", muted: "#a1adc4", line: "#2e3a55",
  action: "#ffc94a", actionInk: "#1c2b4a", good: "#72d99a", bad: "#ffaba2",
};
export const useTheme = (): Theme => (useColorScheme() === "dark" ? dark : light);

export const euros = (cents: number) => `${(cents / 100).toFixed(2).replace(".", ",")} €`;
export const minutes = (seconds: number) => `${Math.max(1, Math.round(seconds / 60))} min`;

export function Button({ label, onPress, disabled = false, plain = false }: {
  label: string; onPress: () => void; disabled?: boolean; plain?: boolean;
}) {
  const t = useTheme();
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityState={{ disabled }}
      disabled={disabled}
      onPress={onPress}
      style={({ pressed }) => [
        styles.button,
        plain ? { backgroundColor: t.panel, borderColor: t.line } : { backgroundColor: t.action, borderColor: t.action },
        (pressed || disabled) && styles.dim,
      ]}
    >
      <Text style={[styles.buttonText, { color: plain ? t.ink : t.actionInk }]}>{label}</Text>
    </Pressable>
  );
}

/** Ligne à choisir dans une liste. */
export function Choice({ title, detail, side, selected, onPress }: {
  title: string; detail?: string; side?: string; selected: boolean; onPress: () => void;
}) {
  const t = useTheme();
  return (
    <Pressable
      accessibilityRole="radio"
      accessibilityState={{ selected, checked: selected }}
      onPress={onPress}
      style={[styles.choice, { backgroundColor: t.panel, borderColor: selected ? t.action : t.line }]}
    >
      <View style={styles.grow}>
        <Text style={[styles.strong, { color: t.ink }]}>{title}</Text>
        {detail !== undefined && <Text style={{ color: t.muted }}>{detail}</Text>}
      </View>
      {side !== undefined && <Text style={[styles.strong, { color: t.ink }]}>{side}</Text>}
    </Pressable>
  );
}

export function Heading({ children }: { children: ReactNode }) {
  const t = useTheme();
  return <Text accessibilityRole="header" style={[styles.heading, { color: t.ink }]}>{children}</Text>;
}

export function Body({ children, tone = "ink" }: { children: ReactNode; tone?: "ink" | "muted" | "bad" | "good" }) {
  const t = useTheme();
  return <Text style={[styles.body, { color: t[tone] }]}>{children}</Text>;
}

const styles = StyleSheet.create({
  button: { borderRadius: 10, borderWidth: 1, paddingVertical: 14, paddingHorizontal: 18, alignItems: "center" },
  buttonText: { fontSize: 16, fontWeight: "600" },
  dim: { opacity: 0.55 },
  choice: { flexDirection: "row", alignItems: "center", gap: 12, borderWidth: 2, borderRadius: 10, padding: 12 },
  grow: { flex: 1 },
  strong: { fontSize: 16, fontWeight: "600" },
  heading: { fontSize: 20, fontWeight: "700" },
  body: { fontSize: 16, lineHeight: 23 },
});
