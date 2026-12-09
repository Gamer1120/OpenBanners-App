// Writes the UMM fixtures (app/src/test/resources/rerouter/umm/) from the saved Bannergress banners.
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { bannerToUmm, combineUmm } from "./banner-to-umm.mjs";

const here = path.dirname(fileURLToPath(import.meta.url));
const res = path.resolve(here, "../../app/src/test/resources/rerouter");
const banner = (id) => JSON.parse(fs.readFileSync(path.join(res, "banners", id + ".json"), "utf8"));
const out = path.join(res, "umm");
fs.mkdirSync(out, { recursive: true });
const write = (name, value) => fs.writeFileSync(path.join(out, name), JSON.stringify(value, null, 2) + "\n");

const ids = ["enschede-downtown-46e6", "diversity-of-twente-2266", "james-webb-space-telescope-d323", "rooftop-dreamer-a5c6"];
ids.forEach((id) => write(id + ".umm.json", bannerToUmm(banner(id))));
write("enschede-combined.umm.json", combineUmm("Enschede combined", ids.slice(0, 3).map((id) => bannerToUmm(banner(id)))));
console.log("fixtures written to", out);
