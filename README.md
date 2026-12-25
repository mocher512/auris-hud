<div align="center">

<img src="res/drawable/ic_launcher.png" width="96" alt="Hybrid HUD Icon" />

# Hybrid HUD (Toyota Auris / Prius Gen 3 HSD)

**Lekki, responsywny kokpit OBD-II na Androida dla hybryd Toyoty (2ZR-FXE / eCVT)**  
*Lightweight, high-contrast Android OBD-II cockpit for Toyota Gen 3 HSD hybrids*

[![Download APK](https://img.shields.io/badge/Download%20APK-v3.7.1-00c853?style=for-the-badge&logo=android&logoColor=white)](https://github.com/mocher512/auris-hud/raw/master/releases/AurisHUD-latest.apk)
[![Android](https://img.shields.io/badge/Android-8.0%2B-1e293b?style=for-the-badge&logo=android&logoColor=7cffb2)](https://github.com/mocher512/auris-hud/raw/master/releases/AurisHUD-latest.apk)

</div>

---

## 📥 Pobieranie / Download

👉 **[Pobierz gotowy plik `AurisHUD-latest.apk` (`v3.7.1`, ~600 KB)](https://github.com/mocher512/auris-hud/raw/master/releases/AurisHUD-latest.apk)**

> **Instalacja / Install:** Pobierz `.apk` na telefon lub radio samochodowe z Androidem, zezwól na instalację z nieznanych źródeł i sparuj adapter OBD-II Bluetooth (zalecane: **OBDLink LX/MX+**, **vLinker MC+/BM+**, **ELM327 v1.5**).  
> *W trybie bez auta możesz od razu włączyć **Tryb Demo** w `OPCJE → HUD`.*

---

## 📸 Zrzuty ekranu / Screenshots

<table>
  <tr>
    <td align="center" width="38%">
      <img src="docs/img/hud_v36_portrait.png" height="380" alt="Portrait HUD v3.6" /><br/>
      <b>Tryb pionowy / Portrait (`v3.6`)</b><br/>
      <sub>Ekonomizer BSFC, 4 konfigurowalne sloty, mini-ekonomizer baterii HV (±kW)</sub>
    </td>
    <td align="center" width="62%">
      <img src="docs/img/hud_v36_landscape.png" width="460" alt="Landscape HUD v3.6" /><br/>
      <b>Tryb poziomy / Landscape (`v3.6`)</b><br/>
      <sub>Pełny ekran lub pływające okno · przełączana pozycja przycisków (Dół/Lewo ↔ Góra/Prawo)</sub>
    </td>
  </tr>
</table>

---

## ✨ Główne funkcje / Key Features

### 🇵🇱 Polski
- **Ekonomizer BSFC na żywo** — płynny pasek pokazujący optymalny dołek sprawności silnika 2ZR-FXE (`215–225 g/kWh`, `η ≈ 37–38%`), fazy nagrzewania (`S1a / S1b / S2 / S3 / S4`), `IDLE CHECK`, `MAX EV`, rekuperację oraz hamowanie klockami (`% w klocki`).
- **Pełna personalizacja (4 lewe sloty + 3 sloty na pasku ekonomizera)** — kliknij dowolny parametr, aby wybrać z 4 zakładek:
  - **NAPĘD:** 5-wierszowa macierz eCVT (*Układ, Koła, Silnik, MG1, MG2* × `RPM / Nm / kW / KM / η%`) + moc baterii HV + `η Auto`.
  - **PALIWO:** spalanie chwilowe, średnie z trasy, średnie od tankowania (z datą i oknem potwierdzenia po skoku `≥ +10%`), poziom baku (`012F` w L/%), zasięg, BSFC, średnie `η%`, `% czasu EV`.
  - **TEMP:** układ 4×2 (`MG1, MG2, Inwerter, Bateria` / `Silnik, Katalizator 013C, Kabina, Zewnętrzna`).
  - **DIAG:** kąt zapłonu, 12V Aux (`ATRV`), EGR (`012C`), `STFT`/`LTFT`, obciążenie ICE, pedał gazu, prąd i napięcie HV, skuteczność rekuperacji.
  - **Przytrzymanie palca (long-press)** na dowolnym parametrze wyświetla szczegółowy opis (co mierzy, co uwzględnia i typowe wartości).
- **Bateria HV + Smart Auto-Fan** — `SOC%`, pływający mini-ekonomizer `±kW` względem realnych limitów `DCL / CCL`, temperatura ogniw, automatyczne sterowanie wentylatorem baterii NiMH (`S2..S6`) oraz diagnostyka 14 bloków (`ΔV` i rezystancja `mΩ`).
- **Tryb pływającego okna i pełnoekranowy / Split-screen** — działa nad Android Auto / Mapami Google lub jako aplikacja pełnoekranowa.
- **Ochrona ekranu OLED** — czarne tło `#000000`, delikatny pixel-shift i niewidoczna mikrosiatka anty-wypaleniowa.
- **4 tryby języka / stylu coachingu:** `PL`, `PL+` (*DAJ MU / LŻEJ / PUŚĆ!*), `EN`, `EN+` (*SEND IT / SWEET! / BACK OFF!*).
- **Smart A/C (`ECU 7C4`) & diagnostyka DTC** — odczyt i kasowanie błędów wszystkich głównych modułów Toyoty + eksport telemetrii do CSV.

### 🇬🇧 English
- **Live BSFC Economizer** — smooth gradient coaching bar tuned to the Toyota 2ZR-FXE peak efficiency sweet spot (`215–225 g/kWh`, `η ≈ 37–38%`), HSD warm-up stages (`S1a–S4`), `MAX EV`, pure regen vs friction braking `%`.
- **Fully customizable layout (4 side slots + 3 economizer bar slots)** — tap any slot to pick from **DRIVE** (5-row eCVT matrix with live `η%`), **FUEL**, **TEMP** (4×2), and **DIAG**. **Long-press any parameter** for an instant explanation of what it measures, includes/excludes, and expected values.
- **HV Battery & Smart Auto-Fan** — `SOC%`, live `±kW` mini-economizer against real `DCL / CCL` limits, proactive NiMH cooling fan control (`S2–S6`), and 14-block HV health check (`ΔV` + `mΩ`).
- **Floating Overlay & Fullscreen / Split-screen** — runs over Android Auto / Google Maps or fullscreen, with configurable button position (`Bottom/Left` or `Top/Right`) and OLED burn-in protection.
- **4 Languages / Coaching Styles:** `PL`, `PL+`, `EN`, `EN+` + built-in **Demo Mode** (`OPT → HUD`).

---

## 🛠 Budowanie ze źródeł / Build from Source

Projekt nie wymaga Gradle'a — kompiluje się w ~10 sekund bezpośrednio narzędziami Android SDK (`aapt` + `ecj`/`javac` + `d8` + `zipalign` + `apksigner`):

```powershell
$env:AURISHUD_KS_PASS = "twoje_haslo"
.\tools\build.ps1
```

Zobacz także dokumentację techniczną PID-ów HSD Gen 3 w [docs/KOMPENDIUM.md](docs/KOMPENDIUM.md).
