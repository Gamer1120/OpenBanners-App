// Bundles the website's rerouter (src/bannerRerouter/umm.js + routeGenerator.js) for node, with i18n stubbed.
// Usage: node tools/rerouter-parity/build.mjs [websiteSrcDir] [outFile]
import path from "node:path";
import { fileURLToPath } from "node:url";
import { createRequire } from "node:module";

const here = path.dirname(fileURLToPath(import.meta.url));
const websiteSrc = path.resolve(process.argv[2] ?? "/mnt/ssd/michael/tmp/ob-app-ref/src");
const outFile = path.resolve(process.argv[3] ?? "/tmp/rerouter-bundle.mjs");
const require = createRequire(path.join(process.env.HOME, "openbanners-src/node_modules/"));
const esbuild = require("esbuild");

await esbuild.build({
  entryPoints: [path.join(here, "entry.js")],
  bundle: true,
  format: "esm",
  platform: "node",
  outfile: outFile,
  logLevel: "warning",
  plugins: [{
    name: "rerouter-parity",
    setup(build) {
      build.onResolve({ filter: /^WEBSITE_SRC\// }, (args) => ({ path: path.join(websiteSrc, args.path.slice("WEBSITE_SRC/".length)) }));
      build.onResolve({ filter: /\/i18n$/ }, () => ({ path: path.join(here, "i18n-stub.js") }));
    },
  }],
});
console.log("bundled", websiteSrc, "->", outFile);
