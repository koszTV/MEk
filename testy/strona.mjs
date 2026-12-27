// Udawana strona Messengera do testów. Zbudowana według nagrania z telefonu, nie jest kopią Facebooka.
export const people = ["Zofia Testowa", "Bartosz Próbny", "Klub Wędkarski", "Ola Zmyślona", "Jan Wymyślony", "Ekipa Remont", "Kasia Fikcyjna", "Tomek Udawany", "Pani Nikt", "Sąsiad Szósty", "Kuzyn Siódmy", "Ósma Osoba"];
const bar = `<div role="banner" class="bar"><a href="/" aria-label="Facebook">f</a><div role="button" aria-label="Szukaj">s</div></div>
  <div class="bar right" role="navigation"><div role="button" aria-label="Menu">m</div><div role="button" aria-label="Powiadomienia">16</div><div role="button" aria-label="Twój profil">p</div></div>`;
const css = `:root{--header-height:56px}*{box-sizing:border-box}body{margin:0;background:#1c1c1d;color:#eee;font:15px sans-serif}
  .bar{position:fixed;top:0;left:0;height:56px;display:flex;gap:8px;align-items:center;padding:0 12px;background:#252728;z-index:3}.bar>*{width:40px;height:40px;border-radius:50%;background:#444}
  .right{left:auto;right:0}.back{position:fixed;top:0;left:0;right:0;height:56px;background:#252728}
  .page{padding:calc(var(--header-height) + 16px) 16px 16px;height:100vh}
  .card{height:100%;background:#242526;border-radius:8px;box-shadow:0 1px 3px #000;display:flex;flex-direction:column;overflow:hidden}
  .head{display:flex;flex-direction:row;align-items:center;padding:12px 16px}.head h1{margin:0;flex:1;font-size:24px}.head [role=button]{width:36px;height:36px;border-radius:50%;background:#3a3b3c;margin-left:8px;flex:none}
  .list{flex:1;overflow-y:auto;padding:0 8px}.list a{display:block;height:72px;padding:12px;color:inherit}
  .msgs{flex:1;overflow-y:auto}.write{display:flex;padding:8px}.write [role=textbox]{flex:1;min-height:36px;border-radius:18px;background:#3a3b3c;padding:8px}`;
export const list = `<div class="page"><div class="card" role="navigation" aria-label="Lista wątków"><div class="head"><h1>Czaty</h1><div role="button" aria-label="Ustawienia">…</div><div role="button" aria-label="Nowa wiadomość">+</div></div>
  <div class="list">${people.map((p, i) => `<a href="/messages/e2ee/t/10000${i}/" aria-label="${p}" role="link">${p}: tajna treść ${i}</a>`).join("")}</div></div></div>`;
export const chat = `<div class="page"><div class="card" role="main"><div class="head"><div role="button" aria-label="Wstecz">w</div><h2>${people[0]}</h2><div role="button" aria-label="Rozpocznij połączenie wideo z ${people[0]}">v</div></div>
  <div class="msgs">${people.map(p => `<div role="row"><div role="gridcell" aria-label="${p} tajna treść">tajna treść</div></div>`).join("")}</div>
  <div class="write"><div role="button" aria-label="Załącz plik">z</div><div role="textbox" contenteditable="true" aria-label="Wiadomość do ${people[0]}"></div><div role="button" aria-label="Wyślij">w</div></div></div></div>`;
export const page = (body, extra = "") => `<!doctype html><meta name=viewport content="width=device-width"><title>Messenger</title><style>${css}${extra}</style><body><div class="back"></div>${bar}<div id="app">${body}</div>`;
