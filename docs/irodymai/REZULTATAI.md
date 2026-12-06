# III etapo patikrų rezultatai

Patikros atliktos 2026-12-06 oficialiame `MatasK05/DoTask_KD1_PSP` klone. Pirminė vietinė `main` revizija buvo `8c4454bb32fdf56057be6ab39ddd0b38cdfc4e62`. Darbiniame medyje prieš pakeitimus Git pakeitimų nerodė.

Atrinktos faktinės vykdymo žurnalų eilutės saugomos [paleidimų išraše](paleidimai.txt).

## Regresija ir duomenys

| Kada | Komanda arba bandymas | Gautas rezultatas |
| --- | --- | --- |
| Prieš funkcinius pakeitimus | `.\mvnw.cmd clean verify`, specialiai paleistas PostgreSQL 17.12 konteineris, `TEST_DB_URL=jdbc:postgresql://localhost:55438/dotask_test` | 39 branduolio atvejai praėjo. Pirmąsyk visi 37 integraciniai atvejai baigėsi konteksto klaida, nes JDBC perdavė serveriui neatpažįstamą `Europe/Kiev` laiko juostą. |
| Ta pati II revizija ir bazė | `$env:JAVA_TOOL_OPTIONS='-Duser.timezone=UTC'`, pakartota `.\mvnw.cmd clean verify` | Surefire 39/39, Failsafe 37/37, klaidų ir praleistų 0. Vilniaus planavimo taisyklės įvestos atskirai domene. |
| Tik rikiavimo papildymas | `.\mvnw.cmd clean verify` toje pačioje PostgreSQL | 41/41 ir 37/37. Abu nauji konfigūracijos atvejai davė laukiamus laikus. |
| Švari III Compose aplinka | `docker compose up --build -d`, tuščias vardinis DB tomas | API paleistas, sukurtos 3 paskyros, 2 erdvės, narystės ir abiejų pradinių savininkų grafikai. |
| II duomenų kopija | `pg_dump -Fc` iš atskiros II testų bazės, `pg_restore --no-owner` į atskirą `dotask_upgrade`, pakeistas tik kopijos 101 pavadinimas į „II etapo redaguota A“, paleistas III JAR | Prieš ir po palyginta 16 senų savininkų eilučių iš visų 5 II lentelių. Surikiuotų eilučių JSON SHA-256 abiem atvejais `79411f64f9f516616fd0fc829945b57cd29bbc17b92a3c31608a4a87baf668de`. Prisijungęs savininkas per HTTP perskaitė pakeistą 101. |
| Galutinis serveris | `.\scripts\Test-Server.ps1` → `.\mvnw.cmd clean verify`, atskiro Compose `test-db` PostgreSQL 17.12 | Surefire **41**, Failsafe **40** (37 regresijos ir 3 `AccountHttpIT`). Visi 81 praėjo. Tą patį rinkinį papildomai praėjo H2. |
| Tapatybė ir rolės | `AccountHttpIT`, tikras HTTP atsitiktiniu prievadu | Registracija 201, dubliuotas vardas 409, klaidingas prisijungimas 401, nario ribų keitimas 403, svetima užduotis 404. Pašalinus narystę tas pats JWT gauna 403. Tikrinta ir DB įrašo būsena. |
| Nutrūkęs DB ryšys | Atskiro apkrovos projekto DB sustabdyta palikus API veikiantį | Prisijungimas gavo 500 ir negavo JWT. Anksčiau išduotu galiojančiu žetonu prašant užduočių gautas 500 be asmeninių duomenų. |
| Perkrovimas | `py -3 scripts/check_restart.py` | Perskaičiuotos 4 sesijos. Perkrovus tik API, tas pats JWT gavo HTTP 200 ir pilnai sutampantį grafiką. Vėliau sustabdžius bei vėl paleidus API ir DB su tuo pačiu tomu emuliatorius prisijungė naujai registruotu vardu ir perskaitė „Telefono darbas“. |

`TestDatabaseGuard` saugo Maven integracinių testų duomenų šaltinį. Apkrovai sukurtas atskiras `dotask-bench` projektas ir `dotask_bench` bazė. Įprastas naršyklės bei APK demonstracinis serveris sukurtas atskirame naujame tome. [Serverio patikros scenarijus](../../scripts/Test-Server.ps1).

## Palaikomumas

**Tikslas** – konfigūracija pakeisti užduočių eilę paliečiant 0 esamų skirstymo ir strategijų failų. Abiejų politikų įvestis vienoda: spalio 5 d. 18:00–20:15, A ir B po 60 min., A LOW terminas spalio 6 d. 21:30, B HIGH terminas spalio 7 d. 21:30, pertrauka 15 min.

| Spring konfigūracija | 18:00–19:00 | 19:15–20:15 |
| --- | --- | --- |
| Numatytoji `deadline` | A | B |
| `dotask.task-order=priority` | B | A |

Papildomai tikrame Compose projekte per HTTP sukurti A ir B, išsaugotas intervalas ir perskaičiuota abiem lentelės konfigūracijomis. Perkūrus tik API su nauja eilės reikšme gauti būtent lentelės laikai.

**Gauta** – 0 keistų failų iš `SchedulingService`, `PlanningCalendar`, `TimeWindow`, `PlanResultValidator`, `TaskComparators` rikiavimo eksperimente. Atskaita buvo užfiksuota prieš jį, kol HEAD ir darbinės šių failų versijos sutapo. Tada perkeltas planuoklio bean iš `DoTaskApplication`, pridėti `SchedulingConfiguration` ir `SchedulingConfigurationTest`. Tik šiam veikiančiam pakeitimui užfiksuotas tikras Git diff. Abi `Comparator` implementacijos jau buvo II etape. III etapas parodė, kad konfigūracijos pasirinkimas pasiekia programos naudojamą planuoklį ir išsaugo laikų taisykles. [Eksperimento patch](strategija.patch).

Pakartokite iš Git šaknies su JDK 21.

```powershell
.\scripts\Test-Strategy.ps1
git apply --stat docs/irodymai/strategija.patch
git diff (git rev-parse 8c4454b:PsipND2Prototype/src/main/java/lt/dotask/domain/SchedulingService.java) (git hash-object -w PsipND3/src/main/java/lt/dotask/domain/SchedulingService.java)
```

Scenarijus laikiname Git indekse atkuria eksperimento palyginimą su įvardyta revizija, parodo visų penkių konkrečių failų diff, palygina eksperimentinį sujungimą ir testą su faktiniais darbiniais failais, paleidžia 39 ankstesnius ir 2 konfigūracijos testus. Laikinas indeksas palieka naudotojo staging būseną savo vietoje. Paskutinė komanda rodo **viso III etapo** domeno pakeitimą: vėliau tos pačios nustatymų tikrinimo eilutės `SchedulingService` iškeltos į `validateSettings`, kad jas naudotų ir saugojimo veiksmas. Skirstymo ciklas ir strategijų palyginimai liko vienodi. [Pakartojimo scenarijus](../../scripts/Test-Strategy.ps1).

## Spartumas

**Sąlygos.** `java.util.Random(42)`, 100 / 500 / 1 000 neatliktų užduočių, trys prioritetai. Trukmė 15–240 min. po 15 min., terminas atsitiktinę iš 30 dienų 22:30. Nuo 2026-10-05 kasdien 18:00–22:30 laisva. Sesija / pertrauka / dienos limitas 120 / 15 / 180. Laikai formuojami per `Europe/Vilnius`, taip pat dienomis po rudeninio laiko pasikeitimo.

Windows 10 x64, AMD Ryzen 5 5600X (6 branduoliai, 12 loginių procesorių), 31,92 GiB RAM. Docker Desktop Linux aplinkai prieinami 12 loginių procesorių ir 15,58 GiB RAM, atskiros CPU ar atminties kvotos paslaugoms nenustatytos. Hosto JDK Zulu 21.0.13.0.3, API JRE Temurin 21.0.13.1, Maven 3.9.11, Spring Boot 3.5.16, PostgreSQL 17.12, Docker Engine 29.10.1, Compose v5.8.1, JMeter 5.6.3. Tai vietinio kompiuterio matavimai.

### Grynas modulis

`PlannerMeasurement.measureFullCalculation` paruošia įvestį prieš matavimą. **Kiekvienam** dydžiui atlieka 20 apšilimų ir 100 matuojamų pilnų `calculate` kvietimų su įprastu įvesties ir išvesties tikrinimu. `System.nanoTime` skirtumas baigiamas iš karto grįžus rezultatui, prieš bandymo teiginius ir CSV įrašymą. Žemiau laikas milisekundėmis.

| Užduotys | I mediana | I p95 | II mediana | II p95 | Sėkmingi kvietimai |
| ---: | ---: | ---: | ---: | ---: | ---: |
| 100 | 0,836 | 1,404 | 0,787 | 3,146 | 100 + 100 |
| 500 | 1,441 | 6,458 | 0,997 | 3,451 | 100 + 100 |
| 1 000 | 2,122 | **7,145** | 1,249 | **1,678** | 100 + 100 |

1 000 užduočių tikslas **p95 ≤ 500 ms** pasiektas abiem paleidimais. Mediana yra dviejų centrinių verčių vidurkis, p95 yra surikiuota reikšmė vietoje `ceil(0,95 × N)`, skaičiuojant nuo 1. [I CSV](module.csv) · [II CSV](module-02.csv) · [Matuojantis JUnit](../../PsipND3/src/test/java/lt/dotask/domain/PlannerMeasurement.java).

### HTTP ir PostgreSQL

Kiekvienas iš 5 jau prisijungusių srautų turi savo 500 užduočių ir 30 intervalų atskiroje erdvėje „matavimas“. Srautui tenka 20 nuoseklių `POST /api/plan`, vienu metu veikia iki 5 srautų. Registracija, duomenų paruošimas ir JWT gavimas vyksta prieš JMeter. `elapsed` apima HTTP atsakymo gavimą su serverio skaičiavimu, transakcija ir išsaugoto rezultato nuskaitymu. JMeter taip pat patikrina HTTP 200, planavimo pradžią, horizontą, `stale=false` ir rezultatą: visų to naudotojo sesijų ID bei laikų ir visų 500 likučių ID bei minučių SHA-256 turi sutapti su Java etalonu. Užklausų antraštės į JTL nerašomos.

| Paleidimas | Atsakymai | Mediana | p95 | Klaidos | Tikslas |
| --- | ---: | ---: | ---: | ---: | --- |
| Pradinis priemonės paleidimas | 0/100 | – | – | 100 užklausų neįvykdyta | Nerastas `jmeter.bat`. Pataisytas vietinis kelias, pridėta vykdomojo failo patikra prieš ruošiant duomenis. |
| I matavimas | 100/100 | 130 ms | **189 ms** | 0 | Pasiektas |
| II matavimas | 100/100 | 126 ms | **227 ms** | 0 | Pasiektas |

Abiejų faktinių serijų tikslas **p95 ≤ 1 500 ms ir 0 klaidų**. Mediana ir p95 imami iš visų atitinkamo JTL eilučių. `run_api.py` papildomai tikrina, ar gautos visos 100. [I JTL](api-01.jtl) · [II JTL](api-02.jtl) · [JMeter scenarijus](../../performance/plan.jmx).

**Projektavimo poveikis.** `SchedulingService.calculate` vieną kartą surikiuoja darbų sąrašą. `PlanningCalendar` laisvus tarpus indeksuoja pagal pradžią (`TreeMap`), dienos likutį randa pagal datą. Paskirstant pavienes sesijas prie DB nesikreipiama. API vienu kartu įkelia vieno žmogaus užduotis bei intervalus ir išsaugo rezultatą transakcijoje. Matavimai įvertina viso šio derinio veikimą. Kiekvieno sprendimo atskiro pagreitėjimo santykis nematuotas. Pasiekti laikai leido palikti esamą JDBC išsaugojimo logiką.

### Pakartojimas

Prieš vykdant nustatykite JDK 21, parenkite `.env` pagal README. Turėkite Python 3 ir Apache JMeter 5.6.3. Toliau nurodytas šiame kompiuteryje įdiegto JMeter kelias.

```powershell
# Iš Git šaknies
Set-Location PsipND3
.\mvnw.cmd '-Dtest=PlannerMeasurement' test
Set-Location ..
py -3 performance/module_results.py
$jmeter = "$env:LOCALAPPDATA\Programs\DoTask-tools\apache-jmeter-5.6.3\bin\jmeter.bat"
py -3 performance/run_api.py --jmeter $jmeter
docker compose -p dotask-bench stop
```

`PlannerMeasurement` sukuria CSV ir 500 užduočių etaloną po `PsipND3/target/measurements`. API scenarijus pats paleidžia atskirą projektą su prievadu **18085**, paruošia tik savo penkias sintetines paskyras ir sukuria naują `target/measurements/api.jtl`. Norėdami išsaugoti papildomą seriją, pateikite `--out` su kitu keliu. Tarp šių dviejų komandų Maven `clean` pašalintų sugeneruotą įvestį. Kitoje aplinkoje naudokite savo `jmeter.bat` kelią. [Duomenų paruošimas ir HTTP rezultatų patikrinimas](../../performance/run_api.py) · [Modulio rezultatų skaičiuoklė](../../performance/module_results.py) · [Apache JMeter CLI](https://jmeter.apache.org/usermanual/get-started.html).
