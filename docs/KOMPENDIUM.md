# Auris HUD + radio K2401 — kompendium

Stan na **2026-12-13, ok. 22:20** (Auris HUD **v3.0.27**).
Co jest ustawione, jak to działa i dlaczego. Stan radia w rozdziale 12 został odczytany z radia przy pisaniu tego pliku.

Oznaczenia: **[auto]** = potwierdzone w samochodzie (odpowiedź sterownika, zrzut ekranu albo relacja kierowcy), **[radio]** = sprawdzone na radiu bez udziału kierowcy, **[nietestowane]** = zrobione, ale bez dowodu.

Adresy IP, MAC-i, numery seryjne i hasła celowo nie są tutaj wpisane — są w lokalnym `AGENT_NOTES.md` (poza gitem).

---

## 1. Z czego to się składa

| Element | Co to jest |
|---|---|
| Samochód | Toyota Auris TS Hybrid (ZWE186, 2ZR-FXE). Brak bramki na OBD — pełny dostęp do CAN 500 kbps. |
| Radio | K2401 (Allwinner), Android 10, root, ekran 1280×720. Wyłącza się razem z zapłonem. |
| Adapter OBD | vLinker FD-Android (układ STN), Bluetooth SPP. Zasilany tylko w READY. |
| Android Auto | aplikacja radia **ZLINK** 6.1.06 (`com.zjinnova.zlink`), telefon po kablu USB. |
| Auris HUD | nasza aplikacja `pl.bartek.aurishud` — wąska kolumna po lewej stronie ekranu. |
| Skrypty radia | `/data/local/tmp/*.sh`, źródła w repo w `tools/radio/`. |
| Stary bąbel | `pl.bartek.autoha` — wycofany, został tylko jako „starter" po włączeniu zapłonu (rozdz. 3). |

Układ ekranu: natywny podział Androida (split-screen). Po lewej HUD o szerokości `HUD_W` (na radiu **195 px**), po prawej ZLINK. Przy tej szerokości Android Auto układa się pionowo: mapa u góry, pogoda i odtwarzacz na dole.

---

## 2. Dostęp do radia z laptopa

1. Telefon udostępnia hotspot, radio jest do niego podłączone.
2. Termux na telefonie robi tunel zwrotny SSH z portu ADB radia do domowego serwera (port 5556).
3. Laptop robi drugi tunel: lokalny port **5557** → serwer:5556, potem `adb connect 127.0.0.1:5557`.

Hasło SSH podawane jest wyłącznie przez bezpieczne okienko (`request_secret`), nigdy w czacie.

Dlaczego tak: radio nie ma stałego adresu ani dostępu z zewnątrz; telefon jest jedynym łączem.

### Zdalny dostęp i Android Auto bez kabla wykluczają się

Radio ma **jedną kartę Wi‑Fi**:
- dla zdalnego dostępu musi być *klientem* hotspotu telefonu,
- dla Android Auto bez kabla musi samo *nadawać sieć*, do której dołącza telefon.

W logu z 04:52:27 widać, jak po podłączeniu do hotspotu radio wyłącza własną sieć (`SoftApManager … Interface was cleanly destroyed`). Skutki, które tej nocy wyglądały jak osobne awarie:
- tunel padał zawsze, gdy startowało Android Auto bez kabla,
- przy włączonym hotspocie telefon w kółko próbował zestawić Android Auto, nie mógł, i każda próba wybijała ELM-a (rozdz. 8).

**Zasada:** praca zdalna = hotspot + Android Auto **po kablu**. Zwykła jazda = hotspot wyłączony, Android Auto bez kabla.

### Pułapki
- Start ZLINK-a albo przełączanie hotspotu potrafi zerwać Wi‑Fi i sesję ADB. Długie polecenia uruchamiać przez `setsid … &` albo `nohup … &`.
- W Git Bash przed `adb shell` ustawić `MSYS_NO_PATHCONV=1`, inaczej ścieżki `/data/...` są psute.
- Nigdy nie używać ciężkiego `dumpsys` w pętli — wieszało radio.
- **Nie restartować radia bez zgody kierowcy.**
- **Błąd w Termuksie „remote port forwarding failed for listen port 5556":** na serwerze wisi stara, martwa sesja z telefonu (telefon zgubił sieć) i trzyma port. Na serwerze: `ps -eo pid,etime,args | grep "sshd: Bartek"`, zabić starszą sesję telefonu, uruchomić `ssh` w Termuksie ponownie.
- Tunel z laptopa jako zadanie w tle żyje najwyżej 2 godziny; potem trzeba go postawić od nowa.
- Wyłączenie zapłonu **usypia** radio, nie restartuje go (tej nocy pracowało ciągiem ponad 10 godzin). Procesy, skrypty i okna przeżywają; pełnego zimnego startu nie widzieliśmy ani razu.

---

## 3. Co się dzieje po włączeniu zapłonu

Stan od v3.0.24 (2026-12-13 04:33):

1. Radio uruchamia swoją „aplikację nawigacyjną" — teraz jest nią **sam Auris HUD**. Ustawienia systemowe radia:
   - `arm_auto_start_navi_when_acc_on=1` (start po zapłonie; było już włączone),
   - `navigation_packagename=pl.bartek.aurishud`, `navigation_classname=pl.bartek.aurishud.MainActivity`, `navigation_appname=Auris HUD`,
   - `persist.sys.navi_set_by_app=pl.bartek.aurishud`.
2. Auris HUD, gdy otworzy się **na pełnym ekranie** na radiu (`!isInMultiWindowMode()` i istnieje `/data/local/tmp/autoha.sh`), sam uruchamia `autoha.sh` — najwyżej raz na 10 s. To samo dzieje się po dotknięciu ikony na pulpicie.
3. `autoha.sh` ustawia system, startuje strażników (`led_keep.sh`, `split_keep.sh`), otwiera HUD po lewej i ZLINK po prawej.
4. Usługa `ObdService` rysuje pastylkę i uchwyt u góry ekranu oraz łączy się z adapterem.

Po zwykłym wyłączeniu i włączeniu zapłonu radio tylko się wybudza: HUD i ZLINK są już w swoich oknach, radio wyciąga HUD-a na wierzch, a `split_keep.sh` przywraca szerokość i ZLINK-a (rozdz. 4.2).

*Dlaczego zmiana:* wcześniej aplikacją startową był stary `pl.bartek.autoha`, który odpalał skrypt przez `nohup … &` — tym samym zawodnym sposobem co stara pastylka (start udawał się w 2 próbach na 10, rozdz. 5.1). Kierowca zgłosił, że po zapłonie nic się nie pojawiło.

Stara aplikacja `pl.bartek.autoha` nie jest już do niczego potrzebna (bąbel wyłączony przez `pm disable …BubbleService`, start przejął HUD). Jej ikona „Auto + HA" nadal uruchamia `autoha.sh`, więc może służyć jako zapas.

Dowody: start HUD-a przy zatrzymanym strażniku → podział gotowy po 4 s, skrypt uruchomiony przez samą aplikację **[radio]**. O 04:37:52 radio samo uruchomiło HUD-a po zapłonie **[auto]**. Kierowca potwierdził poprawny start po zapłonie dwa razy **[auto]**. Pełny zimny start radia **[nietestowane]**.

---

## 4. Skrypty na radiu

Wszystkie leżą w `/data/local/tmp/`, uruchamiane jako root. Źródła: `tools/radio/`.

### 4.1 `autoha.sh` — ustawia ekran: HUD po lewej, Android Auto po prawej

Uruchamiają go: starter po zapłonie, pastylka (dotknięcie „HUD"), `split_keep.sh` (HUD na pełnym ekranie), `obd_keep.sh` (po naprawie Bluetooth).

Kolejność działania:

1. **Blokada 3 s** (`autoha.lock`). Kolejne uruchomienie w ciągu 3 s od poprzedniego nic nie robi.
   *Dlaczego:* kilka dotknięć pod rząd odpalało kilka kopii naraz; biły się o okna (launcher lądował po prawej) i zostawiały podwójnych strażników. Kierowca potwierdził, że po tej zmianie można klikać wielokrotnie **[auto]**.

2. **Szybka ścieżka (~1–2 s).** Warunki: `split_keep.sh` żyje, HUD nadal jest zadokowany po lewej (nie na pełnym ekranie), ZLINK istnieje w innym stosie okien. Wtedy:
   - obce aplikacje z okna HUD-a (np. DSP, ustawienia otwarte z launchera) są przenoszone **pod** ZLINK w prawym oknie,
   - ZLINK idzie na wierzch prawego okna przez `am stack move-task` + `am task focus` — tak samo jak wybranie go z listy ostatnich aplikacji,
   - szerokość lewego okna jest ustawiana dwa razy (z przerwą 0,3 s).

   *Dlaczego:* pełna ścieżka trwała ok. 8 s, bo każde `settings put` kosztuje na tym radiu ok. 0,4 s. Po podejrzeniu innej aplikacji te ustawienia są już zrobione, więc można je pominąć.
   *Dlaczego „pod ZLINK":* inaczej `split_keep.sh` chwilę później sam przenosił zostawioną aplikację na prawo i kładł ją na wierzch — nawigacja wracała i od razu była zasłaniana.
   *Dlaczego nie `am start`:* do 03:42 szybka ścieżka startowała ZLINK-a ponownie z flagą `0x10001000`. Ta flaga znaczy „otwórz w oknie obok aktywnego", więc gdy aktywna była inna aplikacja po prawej, ZLINK lądował na chwilę w wąskim lewym oknie, strażnik przenosił go z powrotem, a ta zmiana rozmiaru **zrywała sesję Android Auto** (proces `z-link` restartował się po każdym powrocie — widział to kierowca i logi).
   Dowód po poprawce: powrót z Home, z aplikacji otwartej po prawej i z DSP — proces `z-link` ten sam (bez restartu), ZLINK ani razu w lewym oknie, mapa na zrzucie ekranu **[radio]**. Palcem przez kierowcę **[nietestowane]**.

3. **Pełna ścieżka** (po starcie radia albo gdy układ jest rozbity):
   - ustawienia systemu:

     | Polecenie | Po co |
     |---|---|
     | `settings put system accelerometer_rotation 0`, `user_rotation 1` | ekran na stałe poziomo |
     | `setprop persist.adb.tcp.port 5555`, `settings put global adb_enabled 1` | ADB po sieci — potrzebne do zdalnego dostępu **i** aplikacji (rozdz. 5.1) |
     | `force_resizable_activities 1`, `enable_non_resizable_multi_window 1` | ZLINK i aplikacje radia nie deklarują obsługi podziału ekranu; to je do niego zmusza |
     | `enable_freeform_support 0` | bez okien swobodnych — robiły bałagan w stosach |
     | `settings delete global policy_control`, `wm overscan 0,0,-48,0` | chowa dolny pasek nawigacji (48 px), pełna wysokość 720 dla aplikacji |
     | `enabled_accessibility_services com.ogesture/...`, `accessibility_enabled 1` | gesty krawędziowe Ogesture: wstecz z prawej, Home i Ostatnie od dołu (zastępują schowany pasek) |

   - start strażników: `led_keep.sh`, `split_keep.sh`, rejestrator Wi‑Fi (4.6), `obd_keep.sh` (tylko gdy nie działa — jego naprawa sama woła `autoha.sh`),
   - `am startservice com.nwd.audioset/...DspServices` — usługa dźwięku DSP radia,
   - `am force-stop priusfan.info.bthsd10` — Hybrid Assistant nie może trzymać adaptera,
   - `am task resizeable <ZLINK> 3` — pozwala zmieniać rozmiar zadania ZLINK-a,
   - jeśli ZLINK utknął w lewym oknie — ten stos jest usuwany,
   - HUD startuje z `--windowingMode 3` (lewe okno), ZLINK z `--windowingMode 4` (prawe), po czym trzykrotnie `am stack resize-docked-stack 0 0 HUD_W 720 …`.

   *Dlaczego kilka razy resize:* system po dokowaniu sam jeszcze poprawia podział; pojedyncze ustawienie bywało nadpisywane.

**`HUD_W`** — pierwsza linia skryptu. To jedyne miejsce, gdzie zapisana jest szerokość kolumny. Zmienia ją aplikacja z menu OPCJE (`sed -i` na tym pliku, wybór 175–250 co 5 px), a `split_keep.sh` czyta ją w każdym obiegu. Na radiu jest **195**, w repo 250 — przy wgrywaniu nowej wersji skryptu trzeba zachować wartość z radia.

**Koniec każdej pełnej ścieżki: `zlink_front`** (dwa razy, z przerwą 1,5 s) — `am task focus` na zadaniu ZLINK-a.
*Dlaczego:* dokowanie HUD-a otwiera systemową listę „wybierz drugą aplikację" i bywało, że zostawała ona na wierzchu zamiast ZLINK-a (zrzut z 04:35). Po poprawce dwa starty od zera kończyły się ZLINK-iem na wierzchu **[radio]**.

**`obd_keep.sh` nie jest już uruchamiany** (od 04:53), a działająca kopia jest zabijana — powód w rozdz. 8.6.

Znany błąd: przy pierwszym przebiegu pełnej ścieżki ZLINK potrafi wylądować w lewym oknie; drugi przebieg to naprawia. Pełna ścieżka nadal startuje ZLINK-a flagą „otwórz obok", więc może zerwać sesję Android Auto — dlatego szybka ścieżka jej nie używa.

### 4.2 `split_keep.sh` — pilnuje podziału ekranu (obieg co 0,7 s)

Pilnuje trzech rzeczy, gdy HUD jest zadokowany po lewej:

1. **Szerokość = `HUD_W`.**
   *Dlaczego się psuła:* przycisk Home minimalizuje lewe okno do 128 px, a SystemUI potem ustawia podział na 50/50.
2. **W lewym oknie jest tylko HUD.** Aplikacje radia startowane z launchera (np. DSP) trafiają do stosu HUD-a i go zasłaniają — są przenoszone do prawego okna, a potem dostają fokus (`am task focus`).
   *Dlaczego fokus:* bez tego po prawej zostawała systemowa lista „wybierz aplikację".
3. **HUD na pełnym ekranie** (otwarty ikoną z launchera) wykryty dwa razy pod rząd → `autoha.sh`, najwyżej raz na 20 s (`split_keep.lastdock`).
   *Dlaczego:* na pełnym ekranie HUD pokazuje stary szeroki układ; nowy układ v3 jest tylko dla wąskiego okna.

4. **Lista „wybierz drugą aplikację" po zapłonie** (od 04:53). Po wybudzeniu radio rozwija zwinięte lewe okno i system pokazuje po prawej tę listę zamiast ZLINK-a. Jeśli zaraz po korekcie szerokości (bez przenoszenia zadań) widoczna jest `RecentsActivity`, strażnik robi `am task focus` na ZLINK-u. Listy otwartej gestem kierowcy nie rusza, bo gest nie zmienia szerokości okna. Log: „recents picker was on the right". Kierowca: po poprawce Android Auto wstaje po zapłonie poprawnie **[auto]**; w logu tej ścieżki jeszcze nie widziałem.

Używa wyłącznie `am stack list` (lekkie). Log: `logcat -s SplitKeep`. Jedna kopia naraz (`split_keep.pid`).
Dowód: Home, DSP, przywrócenie — szerokość zawsze wracała **[radio]**.
Znana pozostałość: launcher zaczyna się od x=138, więc jego skrajna lewa ikona jest w połowie schowana za HUD-em (system nie pozwala zmienić rozmiaru stosu ekranu głównego).

### 4.3 `led_keep.sh` — podświetlenie klawiszy, wygląd dzień/noc, jasność (obieg co 2 s)

1. **Diody klawiszy.** Pisze `1` do `/sys/devices/platform/nwdpower/led_ctrl`, gdy `sys.nwd.mcu.state=1` i `mcu_back_light_state=1`; w przeciwnym razie `0`.
2. **Wygląd Android Auto w trybach wymuszonych** (rozdz. 6). Gdy tryb to `night` albo `day`, a `rw.out.dark` ma inną wartość (radio zmieniło ją po przełączeniu świateł), skrypt wysyła właściwy broadcast ponownie.
3. **Pamięć jasności** (rozdz. 7).
4. Co 8 s sprawdza, czy usługa gestów Ogesture nie została wyłączona, i włącza ją z powrotem.

Czyta tylko `settings get` i pliki — bez `dumpsys`. Jedna kopia naraz (`led_keep.pid`).

### 4.4 `obd_keep.sh` — WYCOFANY 2026-12-13 04:53 (plik został na radiu i w repo)

**Nie jest już uruchamiany przez `autoha.sh`.** Restartowanie Bluetooth radia w chwili, gdy telefon ponawia łączenie Android Auto, tylko przedłużało awarię (rozdz. 8.6). Opis poniżej zostaje jako dokumentacja ręcznej naprawy: `sh /data/local/tmp/obd_keep.sh --force`.

*Problem:* po uśpieniu i wybudzeniu radia jego stos Bluetooth (`gocsdk_8800`) potrafi utknąć z łączem OBD w stanie „connecting" — logcat `nwdbt: … cur obd 1 connecting, so waiting` co sekundę, bez końca. Aplikacja nie ma jak tego odblokować.

*Naprawa:* zabić proces-dziecko `gocsdk_8800` (ten, którego rodzicem nie jest init). Rodzic wznawia go w ok. 20 s i adapter łączy się normalnie. Potem `force-stop` HUD-a i `autoha.sh` (drugi raz, jeśli ZLINK trafił do lewego okna).

Bezpieczniki: stan musi trwać 40 s; między naprawami 10 minut (auto z niezasilanym adapterem nie dostaje restartu Bluetooth w kółko); nic nie robi w trakcie rozmowy telefonicznej (`hfpcall(N)` ≠ 0 w logu).

Test ręczny: `sh /data/local/tmp/obd_keep.sh --force`. Log: `logcat -s ObdKeep`.
Dowód: ręczne zabicie procesu przywracało połączenie **[auto]**. Sam automat w prawdziwym uśpieniu/wybudzeniu **[nietestowane]**.

`dumpsys bluetooth_manager` pokazujące `BLE_TURNING_ON` to na tym radiu stan normalny (własny stos) — nie ruszać `com.android.bluetooth`.

### 4.5 `autoha_ha.sh` — stary układ z Hybrid Assistant

Zapas: lewa kolumna 340 px z aplikacją Hybrid Assistant zamiast HUD-a. Uruchamiany z menu OPCJE w aplikacji. Nadal startuje stary bąbel (nie był aktualizowany).

### 4.6 Rejestrator Wi‑Fi (w `autoha.sh`)

`logcat` z filtrem na usługi Wi‑Fi/hotspotu dopisuje do `/data/local/tmp/wifi_who.log`, kto włącza i wyłącza Wi‑Fi. Powstał, bo coś zrywało łącze. Wynik: usługa systemowa radia (uid 1000) co ok. 11 s robiła `startSoftAp`/`stopSoftAp`, gdy telefon próbował bezprzewodowego Android Auto (rozdz. 8.3).
Przy pisaniu kompendium proces rejestratora **nie działał** (ostatni wpis 02:33) — wystartuje przy następnej pełnej ścieżce `autoha.sh`.

### 4.7 Wgrywanie nowej wersji skryptu

```
adb push tools/radio/X.sh /data/local/tmp/X.sh.new
adb shell 'cp /data/local/tmp/X.sh /data/local/tmp/X.sh.bakN; cp /data/local/tmp/X.sh.new /data/local/tmp/X.sh'
```
Dla `autoha.sh` dodatkowo przywrócić `HUD_W` z radia. Strażnik startuje od nowa po `autoha.sh` (stara kopia jest zabijana przez plik `.pid`). Zasada: skrypt najpierw w repo, potem na radio.

---

## 5. Aplikacja Auris HUD — części związane z radiem

### 5.1 `LocalAdb` — skąd aplikacja ma roota

Zwykła aplikacja nie może przesuwać okien ani pisać do `/data/local/tmp`. Radio ma `adbd` działające jako root i słuchające na porcie 5555, więc aplikacja łączy się z `127.0.0.1:5555` protokołem ADB i wykonuje polecenia powłoki.

Poprawka w v3.0.21: połączenie czeka, aż powłoka sama się zamknie (do 6 s), zamiast stałych 250 ms. Wcześniej gniazdo było zamykane za szybko i dotknięcie pastylki czasem nic nie robiło. Błędy: `logcat -s AurisADB`.

Poprawka w v3.0.23: skrypt przywracający jest uruchamiany przez `trap '' HUP; setsid sh autoha.sh … & sleep 1` zamiast `nohup … &`.
*Dlaczego:* powłoka wywołująca kończyła się od razu po wypuszczeniu skryptu w tło, a `adbd` zabijał wtedy także skrypt, jeśli ten nie zdążył się jeszcze odłączyć. Przy obciążonym radiu przegrywał ten wyścig prawie zawsze. Pomiar na radiu, dotknięcia pastylki co 4 s: przed poprawką skrypt ruszył **2 razy na 10**, po poprawce **15 na 15** **[radio]**.

### 5.2 `HudPill` — pionowa pastylka (78×156 px)

Rysowana przez usługę HUD-a jako okno nakładkowe, więc jest widoczna nad każdą aplikacją. Można ją przeciągać; pozycja i tryb są zapamiętywane.

| Gest | Działanie |
|---|---|
| dotknięcie górnej połowy („HUD") | `autoha.sh` — wraca HUD + Android Auto |
| przytrzymanie górnej połowy (0,6 s) | następny tryb ekranu: AUTO → DZIEŃ → NOC |
| dotknięcie dolnej połowy (kamera) | mały podgląd kamery cofania / zamknięcie |
| przytrzymanie dolnej połowy | duży podgląd kamery (prawie cały ekran) |

Osobny wąski uchwyt u góry na środku ekranu (200×20 px) rozwija panel szybkich ustawień (`cmd statusbar expand-settings`) — tam jest suwak jasności **[nietestowane palcem]**.

Uprawnienia nadane raz na radiu: `pm grant pl.bartek.aurishud android.permission.CAMERA` oraz `appops set pl.bartek.aurishud SYSTEM_ALERT_WINDOW allow`.

### 5.3 `CamOverlay` — podgląd kamery cofania

- Kamera cofania to w Androidzie kamera nr 0 (analogowy dekoder tp9950).
- Działa **tylko podgląd 960×240**; 1280×720 daje zielony obraz. Cała klatka jest rozciągana na okno, bez przycinania.
- Mały podgląd: x=216, y=446, 521×208 px — dokładnie na kafelku pogody w Android Auto **[radio, zrzut ekranu]**.
- Duży podgląd: x=205, y=0, 1075×720 px. Dotknięcie obrazu zamyka.
- Gdy system zabierze kamerę, okno zamyka się samo (callback błędu).
- Wrzucenie wstecznego przy otwartym podglądzie **[nietestowane]**.

Niebieskie linie pomocnicze są już w sygnale wideo (kamera albo adapter) — radio ich nie dorysowuje (`factory_backcar_assist_line_switch=0`), więc z poziomu radia nie da się ich usunąć.

### 5.4 Konsola diagnostyczna (`ConsoleReceiver`)

```
am broadcast -n pl.bartek.aurishud/.ConsoleReceiver -a pl.bartek.aurishud.RAW --es cmd "ATSH7C4;ATCRA7CC;213C;WAIT500;2141"
```
Odpowiedzi: `logcat -s AurisRAW`. Po serii aplikacja sama przywraca ustawienia adaptera.

| Akcja | Do czego |
|---|---|
| `RAW --es cmd "…;…"` | surowe polecenia do adaptera, `WAITms` = pauza |
| `SNAP` | zrzut bieżących danych |
| `CAM --ei on 1 --ei x … --ei y … --ei w … --ei h … --ei sec …` | podgląd kamery w dowolnym miejscu |
| `PILL --es mode auto\|day\|night` | zsynchronizowanie napisu na pastylce |

### 5.5 Samonaprawa połączenia w aplikacji — usunięta w v3.0.25

Do v3.0.24 aplikacja sama restartowała stos Bluetooth radia (`restartBtStack`), gdy adapter „milczał" po otwarciu gniazda dwa razy pod rząd.

*Dlaczego to szkodziło:* radio przyjmuje gniazdo od razu, ale do adaptera dobija się 3–20 s. Aplikacja czekała niecałą sekundę, uznawała ciszę za awarię i zabijała stos — w trakcie łączenia. Restart zrywał też telefon, telefon zaczynał łączenie Android Auto od nowa, a to wybijało ELM-a. W logach tej nocy restartów było kilkanaście.

Od v3.0.25 aplikacja tylko czeka i ponawia (co 1,8 s, po 10 próbach co 4 s), status „Łączę z ELM… (n)". **Ręczny reset w OPCJACH został.**
Hybrid Assistant nigdy stosu nie restartował — i z nim Android Auto + ELM działały razem.

### 5.6 Budowanie i instalacja

- `tools/build.ps1` — bez Gradle (aapt + ecj + d8 + zipalign + apksigner), Java 8, zawsze `-encoding UTF-8`.
- Hasło do klucza w zmiennej `AURISHUD_KS_PASS`; klucz `aurishud.jks` i hasło nigdy nie trafiają do gita.
- Instalacja: `adb install -r AurisHUD.apk`, potem `(nohup sh /data/local/tmp/autoha.sh >/dev/null 2>&1 &)`.

### 5.7 Układ v3 dla szerokiego okna (v3.0.26, 2026-12-13)

Aplikacja ma teraz trzy sposoby rysowania, wybierane z proporcji okna (`HudView.onDraw`):

| Okno | Układ | Kod |
|---|---|---|
| wąskie: szerokość < 0,8 × wysokość (kolumna obok Android Auto, telefon pionowo) | v3 kolumna, logiczne 285×720 | `HudV3.draw` |
| szerokie: szerokość ≥ 1,5 × wysokość (telefon poziomo, radio na pełnym ekranie) | **v3 szeroki**, logiczna wysokość 360 | `HudV3.drawWide` |
| pośrednie (0,8–1,5) | stary pulpit | reszta `HudView` |

Szeroki układ — makieta `docs/hud_v3_wide_mockup.html`, render z telefonu `docs/img/hud_v3_wide_phone.png`:

- **Lewy pas (36%)**: prędkość (największa liczba), stan ELM w prawym górnym rogu, słowo stanu albo kciuk + obroty / znaczek EV, pasek podpowiedzi z podpisami pod spodem, na dole duże kW, a po prawej jedno nad drugim konie mechaniczne i moment na kołach (Nm).
- **Środek (27%)**: kafel spalania (chwilowe duże po lewej; średnie i sprawność po prawej; etap rozgrzewania S1–S4 przy napisie „SPALANIE"), kafel baterii (procent po lewej; temperatury falownika INW i silnika MG2 po prawej), pod nimi kafle SILNIK i BAT HV.
- **Prawa strona (37%)**: kolumny mocy SILNIK i EV na całą wysokość; przy zgaszonym silniku jedna szeroka kolumna EV.
- **Przyciski** OPCJE / DTC / WENT. / LOG pod lewym pasem i środkiem.

Różnice względem wąskiej kolumny: nie ma pionowego paska poziomu baterii (poniżej 42% liczba robi się żółta), nie ma osobnego pola z momentem (Nm jest w lewym pasie; znika w stanach z samym tekstem i gdy dolny wiersz zajmuje „% w klocki").

Żeby nie dublować kodu, z `drawBand` wydzielono wspólne `drawCoach` (pasek + podpisy), `computeConn` (stan ELM) i `wheelNm`; `drawTile`, `drawTiles`, `drawIceCol`, `drawEvCol` dostały wariant „wide". Wąska kolumna po tej zmianie renderuje się tak samo (zrzut 285×720, stan 3).

**Jak sprawdzano** — rendery poza ekranem na telefonie (OPPO, 2400×1080), dane przykładowe `HudV3.demo(n)`:

```
adb shell am broadcast -n pl.bartek.aurishud/.ConsoleReceiver -a pl.bartek.aurishud.SNAP --ei w 2400 --ei h 1080 --ei state 3
adb pull /sdcard/Android/data/pl.bartek.aurishud/files/snap_3_2400x1080.png
```

Stany: 1 jazda na prądzie, 2 MAX EV, 3 silnik w optimum, 4 rekuperacja, 5 za mocne hamowanie, 6 przegrzanie, 7 czekanie na READY, 8 postój z grzaniem, **9 mocne hamowanie klockami z pracującym silnikiem przy 124 km/h** (najciaśniejszy przypadek — mieści się, słowo „HAMUJ LŻEJ" się zwęża). Obejrzane: 1, 3, 5, 7, 8, 9; po poprawce odstępów ponownie tylko 3 i 9.

**Niesprawdzone**: aplikacja otwarta na ekranie telefonu (dotyk w kafle, obrót), jazda z ELM, radio na pełnym ekranie (1280×720 — węższe proporcje niż telefon, liczby mogą się zwęzić).

---

## 6. Tryb dzień / noc w Android Auto

*Co odkryliśmy:* `cmd uimode night yes` zmienia tylko motyw Androida — mapa w Android Auto zostaje jasna, a na K2401 psuje Androidowe Ustawienia (`com.android.settings` renderuje się jako biała plama, co przeżywa restart). Od **v3.0.27** pastylka nie wywołuje `cmd uimode night`.

Prawdziwy łańcuch w radiu:
1. włączenie świateł → jądro zmienia `/sys/class/switch/ill_det_switch/state` (0/1),
2. `com.nwd.kernel.setting` → `com.bt.bc03` (`notifyZlinkDarkMode`),
3. broadcast **`com.zjinnova.zlink.action.OUT_DARK_START`** / **`OUT_DARK_STOP`** + właściwość `rw.out.dark` = 1/0,
4. ZLINK przekazuje telefonowi tryb nocny (log „Wire AA 1 NightMode").

Robimy to samo ręcznie. Tryb zapisany jest w `/data/local/tmp/display_mode`:

| Tryb | Co robi pastylka |
|---|---|
| `auto` | wygląd według stanu świateł odczytanego z `ill_det_switch` (`OUT_DARK_START/STOP` + `rw.out.dark`) |
| `day` | `OUT_DARK_STOP`, `rw.out.dark 0` |
| `night` | `OUT_DARK_START`, `rw.out.dark 1` |

`led_keep.sh` pilnuje trybów wymuszonych: gdy radio po przełączeniu świateł zmieni `rw.out.dark`, skrypt w ciągu 2 s wysyła właściwy broadcast ponownie.

Dowody: ręczny `OUT_DARK_START` → ciemna mapa na zrzucie **[auto]**; zmiana trybu z pastylki → „Wire AA 1/0 NightMode" w ok. 0,5 s **[radio]**; mapa reaguje na włączenie świateł — potwierdził kierowca **[auto]**. Przełączenie świateł w trybie wymuszonym DZIEŃ/NOC **[nietestowane]**.

---

## 7. Pamięć jasności

Cztery profile, każdy pamięta ostatnią jasność ustawioną suwakiem, gdy był aktywny:

| Profil | Kiedy | Plik | Domyślnie |
|---|---|---|---|
| `day` | tryb DZIEŃ | `bright_day` | 255 |
| `night` | tryb NOC | `bright_night` | 75 |
| `auto0` | AUTO, światła wyłączone | `bright_auto0` | 255 |
| `auto1` | AUTO, światła włączone | `bright_auto1` | 75 |

Jak działa (`led_keep.sh`, co 2 s):
- zmiana profilu → ustawia zapamiętaną jasność (`settings put system screen_brightness`),
- przez 3 kolejne obiegi (ok. 6 s) przywraca ją, jeśli coś ją zmieniło — *bo radio po przełączeniu świateł samo ustawia swoją jasność i nie jest to wybór kierowcy*,
- później każda zmiana jasności to ruch suwakiem → zapis do pliku aktywnego profilu (po sekundzie i sprawdzeniu, że tryb się w tym czasie nie zmienił).

**Minimum 60/255.** Poniżej ekran wygląda jak zgaszony (przy 45 kierowca zgłosił „ekran zgasł"). Skrypt nie pozwala zejść niżej i ignoruje błędne wartości w plikach.

Dowody: dzień → 255, noc → 75, auto → 255 w 1–2 s; suwak 200 w dzień i 90 w nocy zapamiętany i przywrócony **[radio]**. Jedna niewyjaśniona wpadka (noc → dzień zostało 75 przez 12 s tuż po restarcie strażnika), nie powtórzyła się w 5 próbach. AUTO z prawdziwymi światłami **[nietestowane]**.

---

## 8. Bluetooth, ELM i Android Auto jednocześnie

### 8.1 Stos Bluetooth radia
Radio ma własny stos `gocsdk_8800` (log `nwdbt`, konfiguracja `/data/goc/bt_conf.ini`). Aplikacja otwiera RFCOMM bezpośrednio, z pominięciem `isEnabled()`.

### 8.2 Utknięcie w „connecting"
Opis i naprawa w rozdz. 4.4 i 5.5.

### 8.3 Telefon próbujący bezprzewodowego Android Auto
*Problem:* telefon na kablu, z włączonym hotspotem, co ok. 12 s otwierał przez Bluetooth kanał SPP bezprzewodowego Android Auto. ZLINK go nie obsługiwał, telefon się rozłączał, a `gocsdk` przy każdym takim rozłączeniu zgłaszał też „OBD disconnected" — ELM nie mógł się utrzymać. `auto_wireless=0` w `bt_conf.ini` tego nie wyłącza (sprawdzone i cofnięte).

*Obejście:* łatana kopia stosu `/data/local/tmp/gocsdk_8800_noaaw`. W dwóch miejscach pliku (offsety 289798 i 291184, bajt +15) ostatni bajt identyfikatora usługi bezprzewodowego AA zmieniony z `0x66` na `0x67`. Telefon nie znajduje usługi, więc przestaje próbować. Kopia jest podmontowana na oryginał:
```
mount -o bind /data/local/tmp/gocsdk_8800_noaaw /system/bin/gocsdk_8800
```
i stos jest restartowany (zabicie procesu-dziecka). Oryginalny plik w `/system` jest nietknięty.

**To znika po restarcie radia.** Skutek uboczny: bezprzewodowe Android Auto nie działa (tylko kabel). Decyzja, czy zrobić to na stałe, jest otwarta.

Dowód: 02:16:37 — mapa Android Auto po kablu i żywy HUD jednocześnie na zrzucie ekranu **[auto]**.

### 8.4 Niewyjaśnione
- 02:07 — ELM zamilkł po połączeniu przy włączonym Bluetooth telefonu (nadawanie SPP stało na „WAITING ACK"); wróciło po wyłączeniu BT w telefonie i automatycznym restarcie stosu.
- Ikona rozmowy w telefonie i „głuche" wprowadzanie głosowe — prawdopodobnie (bez dowodu) zawieszone łącze audio po kilku restartach stosu. Pomogło wyłączenie i włączenie BT w telefonie.
- Android Auto przełączyło się na USB od nowa o 02:45, 02:46 i 03:03, w okolicach instalacji aplikacji i pełnej ścieżki `autoha.sh`. Najpewniej to flaga „otwórz obok" z rozdz. 4.1, niepotwierdzone.
- **Dlaczego radio nie może się dobić do adaptera, gdy telefon jest w trakcie łączenia** (rozdz. 8.6) — czy to radio nie obsługuje dwóch rzeczy naraz, czy adapter przestaje odpowiadać.

### 8.5 Mikrofon
Przycisk mikrofonu w Android Auto otwiera łącze głosowe Bluetooth (HFP) — telefon pokazuje wtedy ikonę rozmowy; to normalne na tym radiu. Wejście mikrofonowe radia (karta dźwiękowa 2) jest stale zajęte przez usługę radia FM, więc nie da się nagrać surowego mikrofonu bez jej zatrzymania.

### 8.6 Co naprawdę wybija ELM-a — obraz po całej nocy

Fakty z logów (`logcat -s nwdbt`):
- **Udane połączenie** (03:57:45): `cmDmAclOpenedSuccessIndHandler … dc0d…` po ok. 3 s, potem `SPP_CONNECT_IND result 0x0` i `on_spp_connected DC0D30E6157B`.
- **Nieudane**: co ok. 19 s `SDC_SEARCH_FAILED` + `SPP_CONNECT_IND result 0x16` — radio woła adapter i nie nawiązuje nawet łącza radiowego. 58 razy pod rząd między 04:03 a 04:08.
- W tym samym czasie telefon co kilkadziesiąt sekund otwiera kanał bezprzewodowego Android Auto (`on_spp_connected spp_num=3`, „spp connected with no socket"), a przy jego zamknięciu radio loguje „OBD disconnected".
- `gocsdk` po restarcie wstaje razem z procesem `z-link` (nowy pid, od nowa certyfikat MFi) — każdy restart Bluetooth zrywa też sesję Android Auto.

Co wykluczone:
- **Zakłócanie przez Wi‑Fi 2,4 GHz** — zatrzymanie ZLINK-a na minutę nic nie dało.
- **Same próby Android Auto jako jedyna przyczyna** — z założoną łatką (zero prób telefonu) radio nadal nie mogło znaleźć adaptera, dopóki telefon miał włączony Bluetooth.
- **Konfiguracja radia** — `bt_conf.ini` czysty: nazwa „Toyota", PIN 1234, na liście telefon i vLinker, `obdaddr` ustawiony. Kopie: `bt_conf.ini.bak`, `.bak2`, `.bak3`.

Co pomagało (obserwacje, nie wyjaśnienie):
- wyłączenie Bluetooth w telefonie: ELM połączony po kilkunastu sekundach (02:10 i 04:29),
- podłączenie kabla: Android Auto zestawia się od razu, telefon przestaje ponawiać, ELM wraca; potem można kabel odpiąć,
- wyjęcie i włożenie adaptera razem z restartem Bluetooth (ok. 05:00) — nie wiadomo, które z dwojga.

**Stan po v3.0.25** (relacja kierowcy, bez logów): w dwóch próbach zapłonu zestawienie Android Auto za każdym razem rozłączyło ELM-a, po czym ELM **wrócił sam**. To zgodne z obrazem powyżej: próby telefonu wybijają ELM-a, ale skoro nikt już nie restartuje stosu, po zestawieniu sesji połączenie się odbudowuje.

Awaryjnie, gdy ELM nie wróci w minutę: wyłączyć i włączyć Bluetooth w telefonie, albo ręczny reset w OPCJACH.

**Łatka `gocsdk_8800_noaaw` jest zdjęta od 04:38** (plik został w `/data/local/tmp/`). Z łatką działa tylko Android Auto po kablu. Założenie: `mount -o bind /data/local/tmp/gocsdk_8800_noaaw /system/bin/gocsdk_8800` i zabicie procesu `gocsdk_8800`, którego rodzicem jest init. Zdjęcie: `umount -l /system/bin/gocsdk_8800` (zwykłe `umount` zwraca „busy") i to samo zabicie procesu.

Prośba o parowanie z ELM-em, która wyskoczyła na telefonie (03:53), znaczy, że to telefon próbował się z nim łączyć — jakaś aplikacja OBD na telefonie. Adapter obsługuje jedno połączenie naraz.

Następny krok diagnostyczny: rejestrator zdarzeń Bluetooth na radiu zapisujący do pliku (jak rejestrator Wi‑Fi), żeby złapać awarię także wtedy, gdy nie ma zdalnego dostępu.

---

## 9. Kamera przednia (wideorejestrator USB)

- Urządzenie USB `1b3f:8301` zgłasza się jako pamięć masowa; jądro radia nie ma sterownika UVC, więc nie jest to zwykła kamera.
- Obsługuje je aplikacja radia `com.ankai.cardvr`. Ma wbudowany ADAS (pas ruchu, pojazd z przodu); jest skalibrowany, ale wyłączony (`adasEnable=0`, `ldwEnable=0`, `fcwEnable=0`). Silnik ADAS działa w tle i zużywa 20–30% procesora.
- Pływające okno tej aplikacji: broadcasty docierają, okno się nie pojawia. Przyczyny nie znaleziono; wszystko przywrócone do stanu wyjściowego.

Podgląd z kamery przedniej w HUD-zie: nierozwiązane.

**Od 2026-12-13 03:46 aplikacja nie pracuje w tle** (na życzenie kierowcy, bez odinstalowania):
- `pm disable com.ankai.cardvr/com.ankai.dvr.receiver.BootBroadcastReceiver` — nie startuje sama po zapłonie ani po podłączeniu USB,
- `cmd appops set com.ankai.cardvr RUN_ANY_IN_BACKGROUND deny` — po wyjściu z aplikacji system zatrzymuje jej usługi,
- `am force-stop com.ankai.cardvr`.

Cofnięcie: `pm enable` tego samego odbiornika i `cmd appops set com.ankai.cardvr RUN_ANY_IN_BACKGROUND allow`.
Kierowca potwierdził, że po zatrzymaniu analizy ADAS gesty Ogesture zaczęły działać normalnie **[auto]**. Czy aplikacja faktycznie nie wraca po zimnym starcie radia — **[nietestowane]**.

**Paski gestów Ogesture — od 2026-12-13 03:50 na radiu jest wersja z grubszymi paskami**: boki 32 px (było 16), dół 28 px (było 12); potwierdzone w liście okien **[radio]**, wygoda palcem **[nietestowane]**.
- Grubość jest w aplikacji wpisana na sztywno, bez ustawienia. Zmienione dwa bajty w `classes.dex` (`vg0.<clinit>`: offset `0x12236e` 12→28, offset `0x12238e` 16→32), poprawione sumy kontrolne pliku, APK podpisany naszym kluczem. Plik: `research/radio/oge_patch/ogesture_wide.apk`, oryginał: `research/radio/ogesture.apk`.
- Inny podpis = trzeba było odinstalować oryginał. **Po świeżej instalacji aplikacja sama się wyłącza**, dopóki nie dostanie zgody na pracę bez oszczędzania baterii. Kolejność, która działa:
  `adb install …`, `dumpsys deviceidle whitelist +com.ogesture`, `settings put secure enabled_accessibility_services com.ogesture/.service.EdgeGestureAccessibilityService`, `settings put secure accessibility_enabled 1`, potem otworzyć aplikację (`am start -n com.ogesture/.MainActivity`) — ekran pokazuje „Gestures are active".
- Prawy pasek (x 1248–1280) zachodzi na pastylkę, jeśli stoi ona przy samej krawędzi — pastylkę można odsunąć.

---

## 10. Sterowniki samochodu — co jest ustalone

Szczegóły wzorów napędu hybrydowego są w `AGENT_NOTES.md` (rozdz. 2). Skrót:

| Sterownik | Adres | Co działa |
|---|---|---|
| Silnik | 7E0 → 7E8 | PID-y OBD; wentylator chłodnicy `30 0B 00 20 00 00` przyjęty (kierowca „chyba słyszy" — powtórzyć przy otwartej masce) |
| Hybryda | 7E2 → 7EA | napięcie, prąd, limity, MG1/MG2, temperatury, SOC, wentylator baterii `30 81 06 0X` |
| Komfort | 7C0 | liczba mrugnięć kierunkowskazu `3B AF 40/80/C0` = 3/5/7 (tylko zapis; zostawione 5) **[auto]**; pipczenie wstecznego `3B AC`; pasy `3B A7` |
| Nadwozie | 750 / 40 | odczyt działa, **każdy zapis odrzucony** (`7F 3B 12`), Techstream też nie mógł → opcje ukryte w aplikacji |
| Klimatyzacja | 7C4 → 7CC | rozdz. 11 |

---

## 11. Klimatyzacja (7C4) — ustalenia z 2026-12-13

Adapter: `ATSH7C4;ATCRA7CC`. **Sterownik odpowiada i przyjmuje polecenia także przy wyłączonym panelu klimatyzacji** **[auto]**.

### Odczyt (usługa 21)

| PID | Znaczenie | Wartości |
|---|---|---|
| `213C` | bieg dmuchawy | `00` wył., `01` bieg 1 … `1F` maks. |
| `2129` | ustawiona temperatura | `00` = LO, `1E` = HI, `0D` przy 22° (przypuszczalnie kroki co 0,5°) |
| `2141` | klapa mieszania [cel, rzeczywista] | `06` przy LO, `5D` przy HI |
| `2143` | klapa kierunku [cel, rzeczywista] | twarz `2F`, twarz+nogi `25`, nogi `11`, nogi+szyba `09`, szyba `05` |
| `2144` | klapa wlotu [cel, rzeczywista] | z zewnątrz `07`, obieg wewnętrzny `13` |
| `2149`, `214A` | sprężarka | różne od zera tylko przy włączonym A/C |
| `2121`, `2122`, `2126`, `212B`, `2153` | czujniki (wartości płyną) | nierozszyfrowane |

Odpowiadają też: 2120, 2124, 213D, 2140, 214B, 214C, 2160, 2161, 217C, 217E, 2180–2182, 2185, 2186, 2189, 2198, 219A, 21A0, 21C0, 21D1–21D4, 21E0–21E2 (znaczenie nieznane).

### Sterowanie (test aktywny, usługa 30: `30 <id> 00 <wartość>`)

| id | Co | Dowód |
|---|---|---|
| `02` | dmuchawa `00`..`1F` | „zaczęło dmuchać, po czym przestało" **[auto]** |
| `21` | klapa mieszania | odczyt doszedł do zadanej wartości, słychać siłownik **[auto]** |
| `23` | klapa kierunku | nogi+tułów → tułów/twarz zgodnie z poleceniem **[auto]** |
| `24` | klapa wlotu | przyjęte, odczyt się zmienia **[auto]** |
| `14`, `17` | przyjęte, działanie nieznane | — |
| `12`, `19`, `20` | odpowiedź `7F 30 12` (inny format) | — |

Zasady:
- **Polecenie dla klapy trzyma ok. 2 s** — trzeba je powtarzać co ok. 1,3 s. Samo podtrzymanie sesji (`3E`) nie wystarcza.
- Dmuchawa trzyma się przy `3E` wysyłanym co 2,5 s.
- Po zakończeniu wysyłania wszystko wraca do ustawień z panelu.
- Wartości poza zakresem klapy są przycinane.

### Otwarte
- **Kierunek ciepło/zimno klapy mieszania.** Panel: LO → `06`, HI → `5D`. Próba ręczna (silnik 41 °C, na zewnątrz −2 °C): przy `08` kierowca czuł cieplej, przy `5D` „naprawdę zimne". To się wyklucza; powtórzyć na rozgrzanym silniku, zanim aplikacja opisze to jako ciepło/zimno.
- Nagrzewnica elektryczna (PTC): brak danych.
- W aplikacji nic z tego jeszcze nie ma.

---

## 12. Stan radia (2026-12-13 ok. 05:00)

- Auris HUD **3.0.25** na radiu (na telefonie od 2026-12-13 po południu **3.0.26**, radio jej jeszcze nie dostało); `HUD_W=195`; tryb `night`; `bright_day=255`, `bright_night=75`.
- Aplikacja startowa radia: `pl.bartek.aurishud`.
- Działają: `split_keep.sh`, `led_keep.sh`. `obd_keep.sh` wycofany. Rejestrator Wi‑Fi startuje z pełną ścieżką `autoha.sh`.
- Skrypty na radiu odpowiadają repo (commit `d20f700`); `autoha.sh` różni się tylko `HUD_W` (195 zamiast 250).
- Bluetooth: oryginalny `gocsdk_8800`, **bez łatki** — Android Auto bez kabla dozwolone.
- Ogesture: wersja z grubszymi paskami (rozdz. 9), wpisana na listę wyjątków oszczędzania baterii.
- `com.ankai.cardvr`: odbiornik startowy wyłączony, praca w tle zabroniona.
- Stary bąbel `pl.bartek.autoha`: usługa wyłączona, aplikacja zainstalowana.
- Kopie skryptów na radiu: `autoha.sh.bak`…`.bak8`, `led_keep.sh.bak`…`.bak4`, `split_keep.sh.bak2`, `.bak3`.

Pliki w `/data/local/tmp/`:

| Plik | Co to |
|---|---|
| `autoha.sh`, `led_keep.sh`, `split_keep.sh`, `obd_keep.sh`, `autoha_ha.sh` | skrypty (rozdz. 4) |
| `*.bak`, `*.bak2`…`*.bak5`, `*.new` | kopie poprzednich wersji i pliki z wgrywania |
| `*.pid`, `autoha.lock`, `split_keep.lastdock` | znaczniki pracy skryptów |
| `display_mode`, `bright_*` | tryb ekranu i pamięć jasności |
| `gocsdk_8800_noaaw` | łatany stos Bluetooth (rozdz. 8.3) |
| `wifi_who.log` | rejestr przełączeń Wi‑Fi |
| `dvr_app_shared.xml.bak` | kopia ustawień aplikacji wideorejestratora |
| `ac_*.txt` | notatki z prób klimatyzacji |

Co przeżywa restart radia: pliki, ustawienia `settings`, wyłączenie starego bąbla, uprawnienia aplikacji.
Co **nie** przeżywa: podmontowany łatany `gocsdk`, `rw.out.dark`, działające skrypty (startuje je `autoha.sh`).

---

## 12a. Obciążenie radia i gesty (pomiar 2026-12-13 03:40)

Radio ma 4 rdzenie i było zajęte w ok. 85–92% (load 9–13). Najwięksi: ZLINK 60–70% jednego rdzenia, aplikacja wideorejestratora `com.ankai.cardvr` łącznie ok. 35%, Auris HUD ok. 18–20%, surfaceflinger i dekoder wideo po ok. 15%. Nasze skrypty-strażnicy: ok. 2% (jedno `am stack list` trwa 0,19 s).

Gesty Ogesture: pasek u dołu ekranu ma **12 px wysokości** i 1024 px szerokości (środek ekranu); paski boczne 16 px. Przy tak zajętym procesorze i tak cienkim pasku gesty Home/Ostatnie łatwo nie łapią. Związek przyczynowy **nie jest udowodniony** — to dwa zmierzone fakty, nie test.

## 13. Niesprawdzone i otwarte

1. **ELM po zapłonie**: bywa wybijany przy zestawianiu Android Auto; po v3.0.25 wracał sam (2 próby). Przyczyna pierwotna nieznana — potrzebny rejestrator Bluetooth (rozdz. 8.6).
2. Pełny zimny start radia (nowa aplikacja startowa, Ogesture, wideorejestrator poza tłem, skrypty).
3. Poprawka na listę „wybierz drugą aplikację" — potwierdzić w logu („recents picker was on the right").
4. Wsteczny bieg przy otwartym podglądzie kamery (kamera musi zostać oddana).
5. Uchwyt u góry ekranu i przełączanie trybów pastylką — palcem.
6. Światła w trybach wymuszonych; jasność w AUTO przy prawdziwych światłach.
7. Klimatyzacja: kierunek klapy mieszania, skala temperatury, nagrzewnica, funkcje w aplikacji.
8. Podgląd kamery przedniej; czy kamera nagrywa bez aplikacji wideorejestratora w tle.
9. Pastylka zasłania znak ograniczenia prędkości, a prawy pasek gestów (32 px) może zachodzić na pastylkę przy krawędzi — można ją przesunąć.
10. Obciążenie procesora przez HUD (ok. 18–20% jednego rdzenia).
11. Liczenie mrugnięć kierunkowskazu po zmianie z aplikacji.
12. Układ v3 dla szerokiego okna (rozdz. 5.7) — zrobiony w v3.0.26 i wgrany na telefon; niesprawdzony na żywym ekranie, w aucie i na radiu na pełnym ekranie.
13. Adapter Vgate iCar Pro 2S z naszą aplikacją (ścieżka zwykłego ELM327) — niesprawdzony w aucie.
14. Wydanie nowszego APK na GitHubie dla telefonu (jest tylko v3.0.5).
