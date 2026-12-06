# DoTask III etapo gynimas

[Gynimo repeticija paprastai (PDF)](GYNIMAS_PAPRASTAI_III.pdf) paaiškina kiekvieną vertinimo kriterijų ir parodo, kokį rezultatą pademonstruoti.

**Trumpa įžanga.** Studentas įveda darbus, jų terminus ir laiką, kada gali dirbti. „DoTask“ paskirsto darbą į sesijas ir parodo likutį. Prisijungęs žmogus valdo savo duomenis pasirinktoje erdvėje. Erdvės savininkas gali keisti jos dienos darbo ribą. Tą pakeitimą galima matyti ir kode, ir perskaičiuotame grafike.

**Prieš demonstraciją** iš Git šaknies vykdykite `docker compose up --build -d`, atverkite `http://localhost:8080`, turėkite vietinę `.env` reikšmę `DEMO_PASSWORD`. APK įdiekite iki naujos paskyros registravimo. Konkrečios Windows komandos yra [README](../README.md).

## 1. Parodykite planuoklį ir vienos erdvės pakeitimą

1. Prisijunkite vardu `fakultetas`. Patikrinkite 120 / 15 / 180 nustatymus, atkurkite savo demo, pasirinkite **2026-10-05 18:00 ir 3 dienas**, spauskite „Apskaičiuoti / perskaičiuoti“. Laikai pateikti Vilniuje.
2. B (102, 120 min.) spalio 5 d. dirbama **18:00–20:00**. A (101, 240 min.) tą dieną dirbama **20:15–21:15**, spalio 6 d. **18:00–20:00** ir **20:15–21:15**. Abiejų likučiai 0. Pašalinus tik 1002, pasirodo pasenusio grafiko žyma. Perskaičiavus lieka dvi pirmos dienos sesijos, A likutis **180 min.** Atkurkite demo.
3. Kitame naršyklės lange prisijunkite vardu `klubas`. Perskaičiuokite nuo tos pačios pradžios. 201 sesija yra spalio 6 d. **17:00–18:30**, dienos limitas **180**.
4. Fakulteto savininko lange įrašykite dienos limitą **120** ir išsaugokite. Pirmiausia matoma pasenusio grafiko žyma. Spauskite perskaičiuoti. Dabar spalio 5 d. yra tik B **18:00–20:00**, spalio 6 d. tik A **18:00–20:00**. A likutis **120**, B **0**. Klubo lange perskaičiuokite dar kartą – 201 sesija ir 180 min. limitas sutampa su ankstesniais.
5. Baigę Fakultetui grąžinkite **180** ir perskaičiuokite. Neteisingas ribas, pvz. 121, patikrina ir serverio testas. Jei atkūrimas atsisako dirbti dėl papildomų jūsų įrašų, išsaugokite juos ir demonstracijai naudokite atskirą Compose projektą su nauju tomu.

**Paaiškinimas.** A turi aukštesnį prioritetą, B ankstesnį terminą. Numatytoji strategija pirmiausia lygina terminą. `WorkspaceRepository.updateSettings` atnaujina `WHERE id=?` ir grafikus pažymi `WHERE tenant_id=?`. `PlanningApplicationService.recalculate` randa būtent šios erdvės ribas ir abiem ID apribotą įvestį. Kitai erdvei nėra bendro keičiamo nustatymų objekto.

## 2. Parodykite, ką tikrina serveris

PowerShell iš Git šaknies prisijunkite nario vardu. Slaptažodis ir JWT lieka terminalo kintamuosiuose.

```powershell
$base = 'http://localhost:8080/api'
$demo = (Get-Content .env | ConvertFrom-StringData).DEMO_PASSWORD
$creds = @{username='narys'; password=$demo} | ConvertTo-Json
$session = Invoke-RestMethod "$base/auth/login" -Method Post -ContentType application/json -Body $creds
$headers = @{Authorization="Bearer $($session.token)"; 'X-Workspace'='fakultetas'}
$limits = @{sessionMaxMinutes=120; breakMinutes=15; dailyLimitMinutes=120} | ConvertTo-Json
try { Invoke-RestMethod "$base/settings" -Headers $headers -Method Put -ContentType application/json -Body $limits } catch { [int]$_.Exception.Response.StatusCode }
curl.exe -s -o NUL -w "%{http_code}" "$base/tasks"
try { Invoke-RestMethod "$base/tasks/101" -Headers $headers } catch { [int]$_.Exception.Response.StatusCode }
$headers['X-Workspace'] = 'klubas'
try { Invoke-RestMethod "$base/tasks" -Headers $headers } catch { [int]$_.Exception.Response.StatusCode }
```

Laukiami kodai eilės tvarka **403, 401, 404, 403**. Paskutinis pavyzdys skirtas pradinei `narys` narystei vien Fakultete. `AccountHttpIT.registrationMembershipAndRevocationUseLiveDatabase` tikrina registraciją, dvi leistinas erdves, atmestą svetimos užduoties skaitymą / keitimą / trynimą ir jos pavadinimą DB po šių veiksmų. Savininkui pašalinus narį kitas jo kreipinys tuo pačiu žetonu gauna 403.

**Kodėl perkrovimas veikia.** PostgreSQL transakcija apima seno grafiko pakeitimą nauju. Jei įrašymas sugenda, išlieka ankstesnė būsena. Po užklausos API atmintyje nereikia prisijungimo sesijos. `py -3 scripts/check_restart.py` parodo HTTP 200 ir prieš bei po proceso perkrovimo sutampantį grafiką su tuo pačiu JWT.

## 3. Paskyra po APK įdiegimo ir visas mobilus scenarijus

1. Emuliatoriuje atverkite įdiegtą DoTask. Naršyklėje **dabar** užregistruokite naują vardą ir prisijunkite. Pasirodo pranešimas, kad erdvių dar nėra. Atsijunkite. Fakulteto savininkas narystės formoje įrašo šį vardą ir spaudžia „Pridėti narį“.
2. Tuo pačiu APK prisijunkite nauju vardu ir pasirinkite **Fakultetas**. Asmeninis užduočių sąrašas tuščias. Telefone sukurkite „Telefono darbas“, 60 min., terminas `2026-10-07T21:30`. Pridėkite `2026-10-05T18:00` – `2026-10-05T20:00` intervalą.
3. Palikite pradžią `2026-10-05T18:00`, 3 dienas. Spauskite „Perskaičiuoti“. Rodoma **18:00–19:00, likutis 0**. Palieskite užduotį, pakeiskite į **135 min.** ir perskaičiuokite. Rodoma **18:00–20:00, likutis 15**.
4. Palieskite intervalą, pabaigą pakeiskite į **21:00**, išsaugokite ir perskaičiuokite. Prisideda **20:15–20:30**, likutis **0**. Pažymėkite „Atlikta“ ir perskaičiuokite. Darbas pašalinamas iš sesijų ir likučių. Nuėmus varnelę jis vėl planuojamas. Prisijungę tuo pačiu vardu naršyklėje matysite tą pačią užduotį ir **135 min.**
5. Palikite telefono darbo ekraną atvertą. Kompiuteryje `docker compose stop api`. Telefone bandykite perskaičiuoti. Ekrane rašoma „Nepavyko susisiekti su serveriu“, grafiko vietoje – „Grafikas neatnaujintas“. Atsijunkite ir dar kartą bandykite prisijungti: kol serveris sustabdytas, darbo ekranas neatidaromas.
6. `docker compose up -d api`. Blogas slaptažodis ir nežinoma paskyra grąžina 401. Teisingi duomenys vėl atveria erdvę ir leidžia perskaičiuoti. Duomenų išlikimui parodyti vykdykite `docker compose stop api db`, `docker compose up -d` ir prisijunkite iš naujo. Naudokite tą patį Compose projektą ir tomą.
7. Primintuvui naudokite **dabartinę Vilniaus datą**. Sukurkite 30 min. užduotį „Priminimo bandymas“ su terminu po 2 val., pridėkite valandos intervalą nuo artimiausio būsimo ketvirčio ir nustatykite planavimo pradžią į to intervalo pradžią. Pirmąsyk atmeskite pranešimų leidimą: grafikas rodomas. Android programos nustatymuose suteikite leidimą ir perskaičiuokite. Iki sesijos likus iki 15 min. pranešimas pasirodo iškart. Pakeitus įvestį, ankstesnis pranešimas atšaukiamas. Vėlesnei sesijai naudojamas sistemos neskubus `AlarmManager` žadintuvas, todėl tikslų suveikimo laiką gali koreguoti įrenginys.

**Stebėta 2026-12-06.** Windows „Android Studio Rabbit 2 | 2026.2.2 Patch 3“ įdiegta iš oficialaus paketo. Projekto Gradle sinchronizacija sėkminga (IDE žurnale 51,304 s). `.\gradlew.bat assembleDebug` sukūrė APK. `adb install -r` grąžino `Success`, veikė `lt.dotask.mobile/.MainActivity`. AVD `DoTask_API_35`, `emulator-5554`, `sdk_gphone64_x86_64`, Android 15 (API 35), WHPX. Scenarijus vykdytas per tikrus Android valdiklius ir Chrome. Patikrintos 60/135 min. trukmės, abu intervalo variantai, atlikimas, blogas slaptažodis, nežinomas vardas, ryšio klaida, pakartojimas ir duomenys po perkrovimo. Gruodžio 6 d. 13:30 Vilniaus sesijai patikrinti abu pranešimų leidimo atvejai ir aktyvaus pranešimo atšaukimas. Surinkto ir emuliatoriuje įdiegto APK SHA-256 sutapo (`6e7b274f6ecd6bef90c73a8ff39c366e2174a78702981632ff8ab45f22a82ccd`). Fizinis telefonas nebandytas, scenarijus patikrintas emuliatoriuje.

[Ekranas su 15 nesuplanuotų minučių](irodymai/android-grafikas.png) · [Ekranas sustabdžius API](irodymai/android-rysio-klaida.png).

## 4. Kur atidaryti kodą ir ką pakeisti gyvai

Serverio keliai žemiau prasideda `PsipND3/src/main/java/lt/dotask/`. IntelliJ `Ctrl+N` leidžia atverti klasę pagal pavadinimą.

| Klausimas | Failas ir metodas | Ką parodyti |
| --- | --- | --- |
| Kas prisijungė? | `security/AccountService.java · login`, `security/SecurityConfiguration.java · decoder` | SQL pagal vardą, BCrypt palyginimas, žetono išdavimas ir jo tikrinimas kitai užklausai. |
| Kodėl narys negali keisti kito žmogaus duomenų? | `web/WorkspaceAccess.java · resolve`, `persistence/PlanningRepository.java · task/updateTask` | Pasirašytas user ID, tikra narystė, SQL su abiem savininko filtrais. |
| Kur panaudotos nustatytos ribos? | `web/PlanningController.java · plan` → `application/PlanningApplicationService.java · recalculate` | Eilutės užraktas, įkeltos ribos, `calculate`, rezultato patikra ir `replaceSchedule`. |
| Kas parenka kitą eilę? | `SchedulingConfiguration.java · schedulingService` ir `domain/TaskComparators.java` | Vienas pasirinkimas visai programai, tie patys laiko paskirstymo metodai. |
| Kas telefone gauna rezultatą? | `android/app/src/main/java/lt/dotask/mobile/MainActivity.java · plan/display/failed` ir `PlanningView.schedule` | Retrofit iškvietimas, serverio sesijų rodymas, atskiras klaidos tekstas ir priminimas. |

**Mažas pratimas.** `SchedulingConfigurationTest.selectsConfiguredOrder` naudoja vienodą 18:00–20:15 intervalą dviem 60 min. darbams. Paleiskite `.\scripts\Test-Strategy.ps1`. A žemas prioritetas ir ankstesnis terminas. Su `deadline` laukiama A/B, su `priority` laukiama B/A, abiem atvejais antra sesija 19:15–20:15. Norėdami tą patį parodyti veikiančiame API, atskiro nario sąraše sukurkite būtent šiuos du darbus ir vieną intervalą. A terminas 2026-10-06 21:30, B HIGH terminas 2026-10-07 21:30. Vieno terminalo konfigūracijos pakeitimas:

```powershell
$env:DOTASK_TASK_ORDER = 'priority'
docker compose up -d api
# Perskaičiuokite to paties nario tą pačią įvestį
Remove-Item Env:DOTASK_TASK_ORDER
docker compose up -d api
```

Eilę nustato proceso konfigūracija, todėl po demonstracijos grįžkite į `deadline`. Fakulteto dienos limito pratime keičiamas vienos erdvės DB įrašas. Šių dviejų pakeitimų taikymo sritis skiriasi.

## 5. Kriterijai ir pateikimas

| Kriterijus | Vertė pagal aprašą | Veiksmas ir patikrinamas įrodymas |
| --- | ---: | --- |
| Projektavimo sprendimas | 1 | Atsekti „Perskaičiuoti“ nuo abiejų ID ir ribų iki sesijų bei DB. `recalculate` jungia komponentus, `SchedulingService` priima ribas. |
| Pagrindinis kokybės atributas | 1,5 | Rikiavimo bandymo Git diff, 0 keistų iš 5 senų algoritmo ir strategijų failų, abu konfigūravimo scenarijai ir 39 senieji testai. |
| SaaS ir paleidimas | 1,5 | Compose iš tuščios aplinkos, 401/403/404, dviejų erdvių rezultatai, dabartinės rolės DB ir tas pats JWT po API perkrovimo. To paties paspaudimo atveju šie įrodymai matuoja prieigą, išlikimą ir izoliaciją. |
| Architektūros dokumentas ir AI | 1 | Mermaid, konkretaus įvedimo kelias, I plano pokyčiai, AI pagalba ir realios patikros [architektūroje](ARCHITEKTURA_III.md). |
| Android | iki 1 | Visa įvestis → grafikas → pakeitimas → atnaujintas grafikas, klaida ir atkūrimas realiame emuliatoriuje. Nauja serverio paskyra naudota po APK įdiegimo. |
| Antras kokybės atributas | iki 1 | 20 apšilimų + 100 modulio matavimų kiekvienam dydžiui, atskirai 5 × 20 HTTP. Du faktiniai paleidimai, etaloninio turinio patikra ir žali duomenys [rezultatuose](irodymai/REZULTATAI.md). |

Papildomų kriterijų skalė yra 0 / 0,5 / 1 kiekvienam. III etapo terminas 2026-12-14 imtinai. Prieš pateikimą studentas patvirtina II etapo atsiskaitymą ir pats pasirenka, kada skelbti pakeitimus.

Patikrinkite iš oficialaus Git šakninio katalogo. `git add -n` parodo būsimą failų rinkinį. Paskutines komandas studentas vykdo peržiūrėjęs pakeitimus.

```powershell
git status -sb
git remote -v
git diff --stat
git status --short
git add -n -A -- .
git add -A -- .
git diff --cached --stat
git diff --cached --check
git commit -m "Įgyvendinti DoTask III etapą"
git push origin main
```
