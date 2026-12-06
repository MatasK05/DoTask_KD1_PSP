# DoTask · III etapas

„DoTask“ sudaro asmeninį darbų grafiką pagal terminus, likusias minutes ir laisvą laiką. Naršyklė ir Android programėlė jungiasi prie to paties Spring Boot API. Paskyros, narystės, erdvės nustatymai ir grafikai saugomi PostgreSQL.

[Architektūra ir palyginimas su I etapu](docs/ARCHITEKTURA_III.md) · [Gynimo eiga ir kriterijai](docs/GYNIMAS_III.md) · [Palaikomumo ir spartos rezultatai](docs/irodymai/REZULTATAI.md) · [I etapo projektas](DoTask_1_etapo_projektavimo_dokumentas.md) · [II etapo prototipo instrukcija](PsipND3/README.md)

## Paleidimas Windows kompiuteryje

Atverkite PowerShell repozitorijos šaknyje, kur yra `compose.yaml`. Šiame kompiuteryje tai `C:\Users\Matas\Desktop\DoTask\DoTask_KD1_PSP`. Paleiskite Docker Desktop su Linux konteineriais. Pirmam surinkimui reikės interneto.

Vieną kartą sugeneruokite vietines paslaptis. Scenarijus iš `.env.example` sukuria `.env`, kiekvienai paslapčiai atskirai paima 32 atsitiktinius baitus. Jei failas jau yra, naudokite esamą.

```powershell
Set-ExecutionPolicy -Scope Process RemoteSigned
.\scripts\Initialize-Environment.ps1
```

Sistemą paleidžia ši komanda.

```powershell
docker compose up --build -d
```

Atverkite [DoTask naršyklėje](http://localhost:8080). Paleidimo būseną rodo `docker compose ps` ir `docker compose logs --tail 30 api`. API ir naršyklei pakanka šių dviejų konteinerių. JDK ir Android Studio kompiuteryje reikalingi tik atitinkamam kūrimui ir testams.

| Vietinis parametras | Paskirtis |
| --- | --- |
| `API_PORT` | Hosto prievadas, pradinė reikšmė 8080. Konteineris klauso `0.0.0.0:8080`, hoste paskelbta kilpinė sąsaja. |
| `DB_NAME`, `DB_USER`, `DB_PASSWORD` | Pirmojo PostgreSQL tomo bazė ir jos savininkas. API naudoja Compose paslaugą `db:5432`. |
| `JWT_SECRET` | Base64 raktas HS256 parašui. Po perkrovimo naudokite tą pačią reikšmę. Pakeitimas panaikina senų žetonų galiojimą. |
| `DEMO_PASSWORD` | Pirmąkart kuriamų demo paskyrų slaptažodis. Esamų paskyrų maišos reikšmės per paleidimą išsaugomos. |
| `TEST_DB_PORT`, `TEST_DB_PASSWORD` | Atskira `dotask_test` su naudotoju `dotask_test`, įprastas hosto prievadas 55439. |
| `DOTASK_TASK_ORDER` | `deadline` arba `priority` visam API procesui. Erdvės planavimo ribos saugomos DB. |

### Pirmas prisijungimas

Vardai `fakultetas` ir `klubas` priklauso atitinkamų erdvių savininkams. `narys` yra Fakulteto narys ir pradeda su tuščiu asmeniniu sąrašu. Vietinį demonstracinį slaptažodį rasite `.env` eilutėje `DEMO_PASSWORD`. Užregistruotam žmogui taikomas jo pasirinktas slaptažodis.

1. Savininko vardu `fakultetas` atverkite grafiką. Spauskite „Atkurti savo demo pavyzdį“, tada perskaičiuokite nuo **2026-10-05 18:00**, **3 dienas**. Lentelėje yra keturios sesijos.
2. Atsijunkite. Formoje įveskite naują vardą bei slaptažodį ir spauskite „Registruotis“. Prisijungę galite atidaryti savo asmeninę erdvę arba sukurti kelias pavadintas erdves. Naršyklės skiltyje „Erdvė“ arba telefono erdvių pasirinkimo lange spauskite „Nauja erdvė“, įveskite pavadinimą ir spauskite „Sukurti erdvę“. Atsidarys nauja erdvė, kurios savininkas esate jūs.
3. Savininko vardu atverkite „Erdvės nariai“ ir pridėkite registruotą paskyrą. Prisijungęs narys pasirenka tą pačią erdvę naršyklės sąraše „Pasirinkite erdvę“ arba telefone paspaudęs „keisti erdvę“.
4. Naudotojo sukurtoje erdvėje pakviestas narys iškart mato savininko užduotis, laisvą laiką ir jau išsaugotą grafiką. Skiltyje „Erdvės nariai“ pažymėkite **„Gali redaguoti“** prie nario vardo, kad jis galėtų keisti užduotis, intervalus ir perskaičiuoti bendrą grafiką. Nuėmus varnelę lieka peržiūra. Narystes ir erdvės nustatymus valdo savininkas.
5. Pakviestas narys gali perjungti „Erdvės planą“ į „Mano asmeninį planą“. Ten pasiekiami ir jo ankstesni asmeniniai įrašai toje erdvėje. Pradinės mokomosios erdvės „Fakultetas“ ir „Klubas“ naudoja individualius planus paskyrų izoliacijai pademonstruoti.

Kai telefone ir naršyklėje atvertas tas pats erdvės planas, abu klientai kas 3 sekundes patikrina jo versiją. Pakeitimus jie parsisiunčia automatiškai. Pakeitus užduotį ar laisvą laiką, ankstesnis grafikas pažymimas kaip pasenęs. Vienam redaktoriui paspaudus „Perskaičiuoti“, visi pamato naujas sesijas.

Gynimo kompiuteryje paleidus Docker, komanda `py -3 scripts/create_showcase.py` paruošia paskyrą `test` ir paprašo jai parinkti slaptažodį. Greta spalio pavyzdžių jos erdvėje bus septynios naujos užduotys ir septyni laisvo laiko intervalai gruodžio 9–17 dienomis. Darbotvarkė apskaičiuojama nuo **2026-12-09 09:00 Vilniaus laiku** dešimčiai dienų. Jei paskyra jau sukurta, komanda jos duomenis išsaugo.

Saugiam sustabdymui naudokite `docker compose stop`, tęsimui `docker compose up -d`. `docker compose down` taip pat išsaugo vardinį tomą, jeigu vykdoma be `-v`. Tam pačiam tomui išlaikykite tą patį Compose projekto vardą ir DB rekvizitus. Demo atkūrimas veikia tik dviejose pradinėse savininko porose. Papildomi asmeniniai įrašai sustabdo atkūrimą su HTTP 409. Nustatymus į 120 / 15 / 180 grąžina savininkas per nustatymų formą.

## Testai ir bandymai

Maven ir Gradle komandoms nustatykite `JAVA_HOME` į JDK 21. Šiame kompiuteryje galima naudoti:

```powershell
$env:JAVA_HOME = "$env:USERPROFILE\Desktop\zulu21.54.109-ca-jdk21.0.13.0.3-win_x64"
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
.\scripts\Test-Server.ps1
```

`Test-Server.ps1` paleidžia atskirą testų PostgreSQL, nustato `TEST_DB_URL`, `TEST_DB_USER`, `TEST_DB_PASSWORD` ir iš `PsipND3` vykdo `.\mvnw.cmd clean verify`. Patikra apima Surefire ir Failsafe. JVM naudoja UTC, vietinio kalendoriaus taisyklės naudoja Vilniaus laiką. Rezultatai yra `PsipND3\target\surefire-reports` ir `failsafe-reports`.

```powershell
.\scripts\Test-Server.ps1 -IntegrationTest PlanningApiIT
.\scripts\Test-Server.ps1 -IntegrationTest AccountHttpIT
.\scripts\Test-Strategy.ps1
py -3 .\scripts\check_restart.py
docker compose --profile test stop test-db
```

Paskutinė Python patikra perskaičiuoja Fakulteto savininko grafiką nuo demonstracinės datos ir perkrauna API. Leiskite ją vietinėje demonstracinėje aplinkoje. Spartos bandymui reikia JDK 21, Python 3, JMeter 5.6.3 ir Docker. [Komandos, apkrovos duomenys ir abu matavimai](docs/irodymai/REZULTATAI.md).

### Vietinis serverio kūrimas

Galima naudoti II etapo `PsipND3\config\local.ps1` ir atskirą vietinę PostgreSQL. Pasirinktoje programos bazėje `schema.sql` pridės III etapo lenteles. Senieji įrašai išlaiko tuos pačius ID. Testų scenarijus aukščiau pats parenka atskirą testų bazę.

```powershell
# Iš Git šaknies
$secret = Get-Content .env | ConvertFrom-StringData
$env:JWT_SECRET = $secret.JWT_SECRET
$env:DEMO_PASSWORD = $secret.DEMO_PASSWORD
$env:JAVA_TOOL_OPTIONS = '-Duser.timezone=UTC'
Set-Location PsipND3
. .\config\local.ps1
.\mvnw.cmd spring-boot:run
```

Vietinis API pagal numatytąją konfigūraciją klauso `127.0.0.1`. Prireikus pasirinkite kitą `PORT` ar sustabdykite Compose API prieš naudodami tą patį prievadą.

## Android

Android Studio lange **Open** pasirinkite šios repozitorijos `android` katalogą. Gradle JDK pasirinkite **JDK 21**. SDK Manager reikalingi **Android SDK Platform 35**, **Build Tools 34.0.0** ir **Platform Tools**. Emuliatoriui naudotas vienas API 35 Google APIs x86_64 atvaizdas, AVD `DoTask_API_35`. Paleiskite jį Device Manager lange. Prisijungimui būtinas veikiantis serveris.

```powershell
Set-Location android
.\gradlew.bat assembleDebug
$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
& $adb devices -l
& $adb install -r .\app\build\outputs\apk\debug\app-debug.apk
& $adb shell am start -n lt.dotask.mobile/.MainActivity
```

APK vieta yra `android\app\build\outputs\apk\debug\app-debug.apk`. Emulatoriaus numatytasis API adresas yra `http://10.0.2.2:8080/`. Kitas hosto prievadas perduodamas vieną kartą, pvz. `.\gradlew.bat assembleDebug '-PapiBaseUrl=http://10.0.2.2:8088/'`. Fiziniam telefonui per USB vykdykite `& $adb reverse tcp:8080 tcp:8080` ir surinkite debug APK su `'-PapiBaseUrl=http://127.0.0.1:8080/'`. Registruojant kitą paskyrą APK ir jo adresas išlieka tie patys. Vietinis HTTP įjungtas debug manifeste.

Telefone pasirinkite erdvę, įrašykite užduotį bei prieinamumą ir spauskite „Perskaičiuoti“. Išsaugotą įrašą palietę galėsite keisti, užduoties formoje yra „Atlikta“. Sesijos ir likučiai rodomi tame pačiame ekrane. Primenant apie artimiausią būsimą sesiją Android gali prašyti pranešimų leidimo. [Gyvo bandymo eiga ir ekrano vaizdai](docs/GYNIMAS_III.md).
