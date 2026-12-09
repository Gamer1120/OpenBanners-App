// Reference values for the JavaScript number/sort behaviour the Kotlin port emulates (JsCompat.kt).
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
const here = path.dirname(fileURLToPath(import.meta.url));

let s = 12345;
const rand = () => { s = (Math.imul(s, 1103515245) + 12345) >>> 0; return s / 4294967296; };
const cases = [];
for (let i = 0; i < 4000; i += 1) {
  const a = (rand() - 0.5) * Math.pow(10, Math.floor(rand() * 8) - 2);
  const b = (rand() - 0.5) * Math.pow(10, Math.floor(rand() * 8) - 2);
  cases.push([a, b]);
}
cases.push([0, 0], [-0, 3], [3, 4], [1e-300, 1e-300], [450, 0.1]);
function compute([a, b]) {
  return [Math.sin(a), Math.cos(a), Math.atan2(a, b), Math.hypot(a, b), a ** 2, Math.round(a), a % b, Math.sqrt(Math.abs(a))];
}
const cold = cases.map(compute);
let hot;
for (let k = 0; k < 300; k += 1) hot = cases.map(compute);
cold.forEach((row, i) => row.forEach((v, j) => {
  if (!Object.is(v, hot[i][j])) throw new Error("JIT differs at " + i + "," + j);
}));
const fixed = cases.slice(0, 1000).map(([a]) => [a / 7, (a / 7).toFixed(1), (a / 7).toFixed(3), (a / 7).toFixed(6)]);

// Sorting with tolerance comparators (not transitive), like repairAnchoredEndApproach's.
const sorts = [];
for (let n of [5, 31, 32, 33, 64, 65, 100, 257, 1000]) {
  const values = Array.from({ length: n }, () => Math.floor(rand() * 50) / 10);
  const indexes = values.map((_, i) => i);
  indexes.sort((l, r) => (Math.abs(values[l] - values[r]) > 0.25 ? values[l] - values[r] : r - l));
  const nanIdx = values.map((_, i) => i);
  nanIdx.sort((l, r) => (values[l] > 4 && values[r] > 4 ? NaN : values[l] - values[r]));
  sorts.push({ values, tolerance: indexes, nan: nanIdx });
}
fs.writeFileSync(path.resolve(here, "../../app/src/test/resources/rerouter/expected/math.json"),
  JSON.stringify({ cases, results: hot, fixed, sorts }) + "\n");
console.log("math reference written");
