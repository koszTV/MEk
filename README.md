# MEK

Nieoficjalna aplikacja na Androida, która otwiera stronę wiadomości Facebooka (`facebook.com/messages`) w oknie WebView. Nie jest powiązana z firmą Meta.

**Stan: mała próba.** Sama strona, bez dodatków. Ma pokazać, czy w WebView działa logowanie, czaty (także szyfrowane), wysyłanie, sygnał o nowej wiadomości w tle oraz mikrofon i kamera.

- Próba ma identyfikator `com.mek.app.proba` i jednorazowy klucz. Prawdziwy MEK dostanie `com.mek.app` i własny stały klucz.
- MEK nie wstrzykuje do strony żadnego skryptu i nie daje jej mostu do telefonu.
- Domyślnie prosi o wersję strony „na komputer”, tak jak Chrome po zaznaczeniu tej opcji. Nie udaje innej przeglądarki ani innego systemu na żadne inne sposoby.
- Dziennik próby zostaje na telefonie. Nie ma w nim nazwisk, treści, adresów rozmów ani haseł.
- Gdy Facebook zablokuje logowanie albo poprosi o weryfikację, MEK tego nie obchodzi.

Budowanie i testy na emulatorach Androida 14, 15 i 16 robi `.github/workflows/build.yml` przy każdej zmianie na gałęzi `feature/**`.
