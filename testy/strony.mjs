// Zapisuje udawane strony dla testów na emulatorze. Użycie: node strony.mjs FOLDER EDYTOR.js
import { mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { list2, chat2, page2, row, life } from "./strona.mjs";
const dir = process.argv[2]; mkdirSync(dir, { recursive: true });
writeFileSync(dir + "/lista.html", page2(list2)); writeFileSync(dir + "/czat.html", page2(chat2));
// Lista, na której test sam „przysyła” wiadomości. Pole pisania to prawdziwy edytor.
writeFileSync(dir + "/nowe.html", page2(list2) + `<script>${readFileSync(process.argv[3], "utf8").replaceAll("</script", "<\\/script")}</script><script>const row = ${row};${life}</script>`);
