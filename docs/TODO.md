# Auris HUD — Lista zmian do zrobienia (TODO)

Zapisane: 2026-12-23 (po wdrożeniu `v3.6.9` na radio K2401 i telefon).

## 1. Pływający HUD nie znika po otwarciu `OPCJE` / `DTC`
- W trybie pływającego okna na radiu (`1280×720`) po otwarciu **`OPCJE`** oraz **`DTC`** okno dialogowe ma otwierać się **obok** pływającego paska HUD, a sam **pływający HUD ma pozostać widoczny** (nie znikać / nie chować się w tle).

## 2. Znacznie większe okno i czcionki w `DTC`
- Okno diagnostyki błędów **`DTC`** (`HudPopups.java`) jest obecnie za małe i nieczytelne na ekranie radia K2401 — powiększyć szerokość okna (obok pływającego HUD-a) oraz wszystkie czcionki (nagłówki, kody błędów, opisy, przyciski).

## 3. Znacznie większe wartości i okno w **Podsumowaniu jazdy**
- W oknie **Podsumowanie jazdy** (`HudPopups.java`) wszystkie liczby i kafelki są obecnie za małe na ekranie radia — wykorzystać pełną dostępną przestrzeń obok HUD-a i mocno powiększyć czcionki wartości (spalanie, dystans, EV%, hamowania, BSFC itd.).

## 4. Kliknięcie w **`POSTÓJ`** (górny baner / napis stanu) otwiera **Podsumowanie jazdy**
- Sprawdzić, dlaczego kliknięcie w napis/kafelek **`POSTÓJ`** (gdy auto stoi) obecnie nie otwiera **Podsumowania jazdy** (ze statystykami hamowań itp.) i podpiąć tam akcję otwierania Podsumowania jazdy.

## 5. Zapamiętywanie trybu pracy wentylatora HV po restarcie + domyślnie `SMART`
- Zapisywać w `SharedPreferences` (`HudSlots`) ostatni wybrany tryb wentylatora baterii HV (`hvFanManual`: `-2` = Smart Auto-Fan, `-1` = Auto ECU, `0..6` = ręczny) i przywracać go automatycznie przy uruchomieniu aplikacji.
- Domyślna wartość przy pierwszym uruchomieniu: **`SMART` (`-2`)**.

## 6. Bieżący podgląd stanów klimatyzacji (`ECU 7C4`) w `OPCJE → AUTO` (Smart A/C)
- W zakładce **`OPCJE → AUTO`** (przy przełącznikach i testach **Smart A/C**) dodać odświeżany na żywo panel stanu klimatyzacji z `ECU 7C4`:
  - aktualny bieg / moc dmuchawy,
  - ustawiona temperatura (kierowca / pasażer),
  - kierunek nawiewu (szyba / twarz / nogi / odparowanie `2143`),
  - stan klimatyzacji / sprężarki (`A/C ON/OFF`, grzanie).
- Ułatwi to weryfikację na żywo w aucie podczas przeklikiwania testów `Mode 30`.
