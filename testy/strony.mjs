// Zapisuje udawane strony dla testów na emulatorze. Użycie: node strony.mjs FOLDER
import { mkdirSync, writeFileSync } from "node:fs";
import { list, chat, page } from "./strona.mjs";
const dir = process.argv[2]; mkdirSync(dir, { recursive: true });
writeFileSync(dir + "/lista.html", page(list)); writeFileSync(dir + "/czat.html", page(chat));
