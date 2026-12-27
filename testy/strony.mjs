// Zapisuje udawane strony dla testów na emulatorze. Użycie: node strony.mjs FOLDER
import { mkdirSync, writeFileSync } from "node:fs";
import { list2, chat2, page2, row } from "./strona.mjs";
const dir = process.argv[2]; mkdirSync(dir, { recursive: true });
writeFileSync(dir + "/lista.html", page2(list2)); writeFileSync(dir + "/czat.html", page2(chat2));
// Lista, na której test sam „przysyła” wiadomości.
writeFileSync(dir + "/nowe.html", page2(list2) + `<script>const row = ${row}; window.setRows = l => { document.querySelector(".grid").innerHTML = l.map(row).join(""); };
document.addEventListener("click", e => { const a = e.target.closest("a"); if (a) { e.preventDefault(); window.opened = a.getAttribute("href"); } });</script>`);
