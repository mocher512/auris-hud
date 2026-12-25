# Auris HUD — Lista zmian (zrealizowane w `v3.7.0`)

Wszystkie poniższe punkty zostały wdrożone w **`v3.7.0`** (2026-12-25):

- [x] **1. Pływający HUD pozostaje widoczny po otwarciu `OPCJE` / `DTC`** — okna dokują się obok pływającego paska bez jego ukrywania i przyciemniania.
- [x] **2. Znacznie większe okno i czcionki w `DTC`** (`HudPopups.java`).
- [x] **3. Znacznie większe wartości i pełnowymiarowe kafelki w Podsumowaniu jazdy** (`HudPopups.java`, `46 sp` na ekranie radia).
- [x] **4. Kliknięcie w `POSTÓJ` (górny baner stanu) otwiera Podsumowanie jazdy** (`HudOverlay.java`, `HudView.java`).
- [x] **5. Zapamiętywanie trybu wentylatora HV po restarcie + domyślnie `SMART` (`-2`)** (`ObdData.java`, `ObdService.java`).
- [x] **6. Bieżący odczyt stanów klimatyzacji (`ECU 7C4`: `213C`, `2129`, `2143`, `2144`, `2149`) w `OPCJE → AUTO`** (`HudOptions.java`, `ObdService.java`, `DemoSim.java`).
- [x] **7. Poprawka wykrywania `S3 → S4` (Idle Check)** — wymaga `iceRpm < 100 && speedKmh <= 10` zamiast `< 60` (`ObdData.java`).
