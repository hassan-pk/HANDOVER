export type ItemKind =
  | 'laptop'
  | 'phone'
  | 'tablet'
  | 'camera'
  | 'drill'
  | 'laser'
  | 'saw'
  | 'ladder'
  | 'key'
  | 'card'
  | 'vehicle'
  | 'monitor'
  | 'audio'
  | 'box';

/** The first rule that fits wins; the name is tried before the category because it is more exact. */
const RULES: readonly [ItemKind, RegExp][] = [
  ['card', /access card|key ?card|badge|ausweis/],
  ['key', /\bkeys?\b|schl(ü|ue)ssel/],
  ['tablet', /\bipad|tablet|galaxy tab/],
  ['phone', /phone|pixel|galaxy|handy|smartphone/],
  ['laptop', /laptop|notebook|macbook|thinkpad|chromebook|computer/],
  ['monitor', /monitor|display|screen|projector|beamer/],
  ['camera', /camera|canon|nikon|sony a|gopro|lens|kamera/],
  ['laser', /laser|level|measur/],
  ['saw', /saw|stihl|säge/],
  ['ladder', /ladder|leiter|scaffold/],
  ['vehicle', /vehicle|\bcar\b|\bvan\b|transporter|truck|sprinter|fahrzeug/],
  ['audio', /headset|headphone|speaker|microphone|audio/],
  ['drill', /drill|hilti|makita|tool|grinder|driver|bosch|werkzeug/],
];

export function itemKind(category: string, name = ''): ItemKind {
  for (const text of [name.toLowerCase(), category.toLowerCase()]) {
    const rule = text && RULES.find(([, pattern]) => pattern.test(text));
    if (rule) return rule[0];
  }
  return 'box';
}
