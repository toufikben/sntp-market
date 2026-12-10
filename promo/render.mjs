import { execFileSync } from "node:child_process";
import { existsSync, mkdirSync, readFileSync, readdirSync, rmSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import puppeteer from "puppeteer";

const HERE = dirname(fileURLToPath(import.meta.url)); // promo/
const TEMPLATE = join(HERE, "template", "index.html");
const FILMS_DIR = join(HERE, "films");
const OUT_DIR = join(HERE, "out");
const FPS = 24;

const wanted = process.argv.slice(2).filter((a) => !a.startsWith("--"));
const filmFiles = readdirSync(FILMS_DIR)
  .filter((f) => f.endsWith(".json"))
  .filter((f) => wanted.length === 0 || wanted.includes(f.replace(/\.json$/, "")))
  .sort();
if (filmFiles.length === 0) { console.error("no films matched"); process.exit(1); }

mkdirSync(OUT_DIR, { recursive: true });
const templateHtml = readFileSync(TEMPLATE, "utf8");
if (!templateHtml.includes("/*__FILM__*/null")) throw new Error("template missing FILM injection token");

const browser = await puppeteer.launch({ headless: true, args: ["--no-sandbox", "--disable-gpu"] });
try {
  for (const file of filmFiles) {
    const film = JSON.parse(readFileSync(join(FILMS_DIR, file), "utf8"));
    const slug = film.slug;
    const pageHtml = templateHtml.replace("/*__FILM__*/null", JSON.stringify(film));
    const pagePath = join(HERE, "template", `film-${slug}.html`);
    writeFileSync(pagePath, pageHtml);

    const page = await browser.newPage();
    await page.setViewport({ width: 1080, height: 1920 });
    await page.goto(`file://${pagePath.replaceAll("\\", "/")}`, { waitUntil: "load", timeout: 60000 });
    await page.waitForFunction("window.READY === true", { timeout: 30000 });
    const dur = await page.evaluate("window.DUR");
    const frames = Math.ceil(dur * FPS);
    const framesDir = join(OUT_DIR, `frames-${slug}`);
    rmSync(framesDir, { recursive: true, force: true });
    mkdirSync(framesDir, { recursive: true });
    const t0 = Date.now();
    for (let i = 0; i < frames; i++) {
      const t = i / FPS;
      await page.evaluate((tt) => window.render(tt), t);
      await page.screenshot({ path: join(framesDir, `f${String(i).padStart(5, "0")}.png`), type: "png" });
    }
    await page.close();

    const out = join(OUT_DIR, `${slug}.mp4`);
    execFileSync("ffmpeg", [
      "-y", "-framerate", String(FPS), "-i", join(framesDir, "f%05d.png"),
      "-c:v", "libx264", "-pix_fmt", "yuv420p", "-crf", "20",
      "-movflags", "+faststart",
      out,
    ], { stdio: "inherit" });
    rmSync(framesDir, { recursive: true, force: true });
    console.log(`${slug}: ${dur.toFixed(1)}s, ${frames} frames, rendered in ${((Date.now() - t0) / 1000).toFixed(1)}s -> ${out}`);
  }
} finally {
  await browser.close();
}
console.log("done");
