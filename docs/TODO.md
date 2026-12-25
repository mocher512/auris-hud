# Auris HUD — Lista zmian (zrealizowane w `v3.7.0`)

Wszystkie poniższe punkty zostały wdrożone w **`v3.7.0`** (2026-12-25):

- [x] **1. Pływający HUD pozostaje widoczny po otwarciu `OPCJE` / `DTC`** — okna dokują się obok pływającego paska bez jego ukrywania i przyciemniania.
- [x] **2. Znacznie większe okno i czcionki w `DTC`** (`HudPopups.java`).
- [x] **3. Znacznie większe wartości i pełnowymiarowe kafelki w Podsumowaniu jazdy** (`HudPopups.java`, `46 sp` na ekranie radia).
- [x] **4. Kliknięcie w `POSTÓJ` (górny baner stanu) otwiera Podsumowanie jazdy** (`HudOverlay.java`, `HudView.java`).
- [x] **5. Zapamiętywanie trybu wentylatora HV po restarcie + domyślnie `SMART` (`-2`)** (`ObdData.java`, `ObdService.java`).
- [x] **6. Bieżący odczyt stanów klimatyzacji (`ECU 7C4`: `213C`, `2129`, `2143`, `2144`, `2149`) w `OPCJE → AUTO`** (`HudOptions.java`, `ObdService.java`, `DemoSim.java`).
- [x] **7. Poprawka wykrywania `S3 → S4` (Idle Check)** — wymaga `iceRpm < 100 && speedKmh <= 10` zamiast `< 60` (`ObdData.java`).

## Zapisane pomysły na kolejną paczkę (CAN / Bak / Podsumowanie — 2026-12-25)
- **Live CAN z licznika zegarów (potwierdzone na Aurisie użytkownika w `can_summary_20261226_001856.csv`):**
  - `0x611` (1 Hz): bajty `5..7` = **ODO** (`393 840 km`, rozdz. 1 km)
  - `0x615` (~0.1 Hz): bajty `5..7` = **Trip B** (`8468.4 km`, rozdz. 0.1 km)
  - `0x619` (~0.1 Hz): bajty `5..6` = fabryczny zasięg (`460 km` — nie zastępować nim naszego, bo Toyota zaniża przez rezerwę)
  - `0x61A` (~0.1 Hz): bajty `5..6` = **średnie spalanie z zegarów** (`5.0 L/100`, rozdz. 0.1) — użytkownik zawsze zeruje je razem z `Trip A` przy tankowaniu!
- **Bez-lukowe spalanie z baku:** używać przebiegu z CAN (`0x611`/`0x615`, ew. `7E0 0131`) do wykrywania luk bez aplikacji i korygowania/doszacowywania baku (oraz opcjonalnie korekty z `0x61A × fuelCalib`).
- **Realny zasięg w Podsumowaniu jazdy:** liczyć samemu z naszego realnego spalania z baku i pokazywać bezpośrednio w karcie **Podsumowanie jazdy** (oprócz kafelka `Zasięg km` dostępnego w `OPCJE → KAFELKI`).
