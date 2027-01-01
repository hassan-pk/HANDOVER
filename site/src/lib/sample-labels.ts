/**
 * Pictures of labels for the printed sheet. They look like QR codes but hold no data, so nobody
 * scans one and ends up somewhere. Always the same pattern for the same number, so that two builds
 * give the same page.
 */
const SIZE = 21;

export function samplePattern(seed: number): string {
  let s = (seed + 7) * 7919;
  let d = '';
  for (let y = 0; y < SIZE; y++) {
    let run = 0;
    for (let x = 0; x <= SIZE; x++) {
      // The three corner marks keep their place.
      const corner = (x < 8 && y < 8) || (x > 12 && y < 8) || (x < 8 && y > 12);
      let dark = false;
      if (x < SIZE && !corner) {
        s = (s * 1103515245 + 12345) % 2147483648;
        dark = s % 97 < 46;
      }
      if (dark) run++;
      else if (run > 0) {
        // One bar for neighbouring squares keeps the page small.
        d += `M${x - run} ${y}h${run}v1h-${run}z`;
        run = 0;
      }
    }
  }
  return d;
}
