// Configuration helpers for send-push.

/** `project_id` from a service-account JSON file, or null. Never throws. */
export function projectIdOf(serviceAccountJson: string): string | null {
  try {
    const id = JSON.parse(serviceAccountJson)?.project_id;
    return typeof id === "string" && id ? id : null;
  } catch {
    return null;
  }
}
