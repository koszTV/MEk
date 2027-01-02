# MEK

Nieoficjalna aplikacja na Androida, która otwiera stronę wiadomości Facebooka (`facebook.com/messages`) w oknie WebView i dopasowuje ją do telefonu. Nie jest powiązana z firmą Meta.

- **Dodatki** (`skrypty/`) działają tylko na `/messages` po zalogowaniu. Nie działają na logowaniu ani weryfikacji i wyłączają się, gdy na ekranie jest pole hasła.
- **Układ** (`layout.js`) zmienia tylko wygląd. Jeśli po zmianie widać mniej niż przed nią, sam się wycofuje.
- **Raport układu** opisuje budowę strony bez nazwisk, treści i numerów rozmów. Zostaje na telefonie, dopóki go nie skopiujesz.
- **Powiadomienia** (włączane w menu) działają też przy zgaszonym ekranie i zamkniętym oknie: Odpowiedz, Przeczytane, Wycisz, a przy połączeniach dzwonek, Odbierz i Odrzuć. Na zablokowanym ekranie widać, kto dzwoni, ale nie widać rozmów. Wycisz dotyczy tylko wiadomości. Odpowiedź idzie tylko do czatu o tym samym identyfikatorze, a w razie wątpliwości nie jest wysyłana.
- **Rozmowy** otwierają się w osobnym oknie nad listą. W menu można wrócić do jednego okna.
- **Brak połączenia przy włączonym VPN-ie:** blokady śledzenia w aplikacjach (np. DuckDuckGo) uznają Facebooka w MEK-u za śledzenie. Trzeba dodać w nich wyjątek dla MEK-a.
- **Pliki z czatu** zapisują się tam, gdzie wskażesz w oknie Androida, także z czatów szyfrowanych. Uszkodzony albo niepełny plik nie zostaje.
- **Aktualizacja dodatków** to jedna paczka podpisana kluczem APK. Instaluje się dopiero po zgodzie w menu.
- MEK prosi o wersję strony „na komputer”, jak Chrome po zaznaczeniu tej opcji. Nie obchodzi blokad ani weryfikacji.

## Klucz (raz, na Linuksie)

`scripts/klucz.sh` tworzy klucz w folderze `~/mek-klucz` i pomaga dodać go jako sekret `MEK_SIGNING_BUNDLE`. Identyfikator `com.mek.app` i klucz nigdy się nie zmieniają.

## Wydawanie

Każda zmiana na `feature/mek` przechodzi testy skryptów, kodu i emulatorów Androida 14, 15 i 16 (raporty: gałąź `mek-wyniki`). Wydanie następuje tylko wtedy, gdy opis zmiany zawiera `[wydaj apk]` (gałąź `mek-apk`) albo `[wydaj dodatki]` (gałąź `mek-packs`).
