// English-only stand-in for the website's src/i18n (the parity harness has no translations).
function fill(text, vars) {
  if (!vars) return text;
  return String(text).replace(/\{(\w+)\}/g, (m, k) => (k in vars ? String(vars[k]) : m));
}
export const t = (text, vars) => fill(text, vars);
export const tk = (text) => text;
export const tn = (one, other, count, vars) => fill(count === 1 ? one : other, { count, ...(vars || {}) });
export const getLanguage = () => "en";
