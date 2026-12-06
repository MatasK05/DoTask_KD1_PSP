# DoTask architektūra

Studentas įveda darbus ir laiką, kada gali juos atlikti. API vienam žmogui pasirinktoje erdvėje apskaičiuoja sesijas ir kiekvieno darbo likutį. Tos pačios paskyros naršyklėje ir telefone mato tą pačią išsaugotą būseną.

```mermaid
flowchart LR
    W["Naršyklė · HTML ir JavaScript"] -->|HTTP / JSON| SEC
    A["Android · XML ir Retrofit"] -->|HTTP / JSON| SEC
    A --> R["Vietinis Android priminimas"]
    subgraph API["Docker · Spring Boot API"]
        SEC["SecurityFilterChain · JWT"] --> AUTH["AuthController / AccountService"]
        SEC --> WEB["PlanningController / WorkspaceController"]
        WEB --> ACCESS["WorkspaceAccess / WorkspaceService"]
        WEB --> APP["PlanningApplicationService"]
        APP -->|"užduotys, laikas, ribos"| CORE["SchedulingService · grynas Java"]
        POLICY["SchedulingConfiguration · Comparator"] --> CORE
        CORE -->|"sesijos, likučiai"| APP
        APP --> REPO["PlanningRepository / WorkspaceRepository"]
        ACCESS --> REPO
    end
    REPO <-->|JDBC| DB[("Docker · PostgreSQL 17 · vardinis tomas")]
    AUTH <-->|"paskyra ir BCrypt maiša"| DB
```

## Vieno paspaudimo kelias

Fakulteto savininkas pasirenka spalio 5 d. 18:00 pradžią ir tris dienas. Jo erdvėje nustatytas 120 min. dienos limitas.

1. `PsipND3/src/main/resources/static/app.js` grafiko formos `submit` kviečia `api('/plan', 'POST', …)`. Android alternatyva yra `MainActivity.plan` ir `DoTaskApi.plan`. Klientas perduoda pradžią, horizontą, `Authorization: Bearer …` ir pasirinktą `X-Workspace: fakultetas`.
2. `SecurityConfiguration.apiSecurity` prieš valdiklį pritaiko Spring Security Bearer filtrą. `JwtDecoder` tikrina HS256 parašą, išdavėją ir galiojimą. Tapatybė yra pasirašytas paskyros ID lauke `sub`. Žetoną prieš tai išdavė `AccountService.login`, PostgreSQL suradęs vardą ir patikrinęs slaptažodį per `PasswordEncoder.matches`.
3. `PlanningController.plan` kviečia `WorkspaceAccess.resolve`. `WorkspaceService.membership` ir `WorkspaceRepository.membership` pagal prisijungusiojo ID bei pasirinktą raktą ieško dabartinės narystės. Pašalinus narystę kitas kreipinys gauna 403. Tik iš šios užklausos gaunama pora, kurią toliau naudoja serveris. `TimeInput.parse` Vilniaus laiką paverčia `Instant`.
4. `PlanningApplicationService.recalculate` pradeda vieną transakciją. `lockContext` užrakina asmeninę planavimo eilutę. `tasks` ir `availability` filtruoja **tenant_id ir owner_user_id**. `WorkspaceRepository.settings` pagal **tenant_id** įkelia sesijos, pertraukos ir dienos ribas. Čia III etapas prijungia erdvės sprendimą prie II etapo modulio.
5. `SchedulingService.calculate` patikrina įvestį, vieną kartą surikiuoja neatliktus darbus, perduoda laisvus tarpus `PlanningCalendar` ir patikrina išvestį per `PlanResultValidator`. Numatytasis `Comparator` rikiuoja pagal terminą, prioritetą ir ID. 120 min. riba skaičiuoja darbą su visomis to žmogaus užduotimis per vieną Vilniaus dieną.
6. `PlanningRepository.replaceSchedule` pakeičia sesijas, likučius ir metaduomenis. Paslaugos transakcijai pasibaigus, HTTP atsakyme grįžta `SavedSchedule`. Sesijų pradžia ir pabaiga perduodamos UTC, abu klientai jas rodo Vilniaus laiku. Spalio 5 d. B dirbama 18:00–20:00, spalio 6 d. A dirbama 18:00–20:00. A lieka 120 min., B lieka 0. Užduoties `remainingMinutes` išlieka jos įvesties reikšmė.

**Kur keisti taisyklę.** Užduočių eiliškumo **Strategy** jau išreikšta `Comparator<Task>`. `SchedulingConfiguration.schedulingService` parenka esamą `TaskComparators.priorityFirst()` arba `deadlineFirst()`. `SchedulingConfigurationTest.selectsConfiguredOrder` tikrina abu realius Spring konfigūracijos variantus. Jei keičiasi erdvės dienos limitas, savininkas jį išsaugo per `WorkspaceService.settings`. `AccountHttpIT.ownerLimitsChangeOnlyFacultyPlans` tikrina ir kitos erdvės rezultatą.

## Duomenys ir prieiga

| Dalis | Savininkas ir atsakomybė |
| --- | --- |
| `app_account` | Visam serveriui unikalus normalizuotas vardas ir adaptyvi slaptažodžio maiša. `register` sukuria paskyrą, unikalumą užtikrina ir DB apribojimas. Nauja paskyra pradeda su nuliu narysčių. |
| `workspace` | Stabilus erdvės ID bei raktas, pavadinimas ir trys ribos. `updateSettings` vienoje transakcijoje pakeičia tos erdvės reikšmes ir pažymi jos asmeninius grafikus pasenusiais. |
| `workspace_member` | Pora `(tenant_id,user_id)` ir rolė `OWNER` arba `MEMBER`. `WorkspaceService.requireOwner` užrakina erdvę ir perskaito dabartinę rolę prieš valdant narius ar ribas. |
| `demo_context` | Iš II etapo paveldėtas kiekvienos planuojančios poros įrašas su paskutinio plano pradžia, horizontu ir `stale`. Narystės pašalinimas atima prieigą, išsaugo asmeninę istoriją. Grąžinus narystę ji vėl prieinama. |
| `task`, `availability` | Asmeniniai įrašai. Užklausa pagal ID turi ir abu savininko filtrus. Net tos pačios erdvės savininkas gauna 404, kai prašo nario užduoties. |
| `work_session`, `unscheduled_work` | Paskutinis patikrintas konkrečios poros rezultatas. Sudėtinis išorinis raktas į užduotį apima abiejų savininkų ID. `PlanningApiIT` patikrina DB apribojimą ir visos senos būsenos atkūrimą įrašymo klaidos atveju. |

**Transakcija** susieja vieno veiksmo SQL pakeitimus. **HTTP sesija** saugotų kliento būseną tarp kreipinių serveryje. Čia `SessionCreationPolicy.STATELESS` leidžia kitam API procesui su tuo pačiu raktu patikrinti žetoną ir perskaityti grafiką iš PostgreSQL. [Perkrovimo bandymas](../scripts/check_restart.py) · [Spring Security JWT dokumentacija](https://docs.spring.io/spring-security/reference/servlet/oauth2/resource-server/jwt.html).

Ankstesnis `X-Demo-Context` tapatybės nebesuteikia. `DemoInitializer.run` vienoje transakcijoje parengia pradines erdves, paskyras ir pavyzdžius. Fiksuotų II etapo porų ID leidžia priskirti tuos pačius senus įrašus. Tik naujai kuriami demo elementai užpildomi, tik žinoma pora `DemoFixtures.supports` gali prašyti saugaus atkūrimo. Pasikartojantis serverio paleidimas išsaugo registruotą paskyrą ir pašalintos narystės būseną.

## Kas pasikeitė nuo I etapo ir kodėl

| I etapo planas | Įgyvendinimas | Priežastis | Pasekmė ir patikra |
| --- | --- | --- | --- |
| Vienas grynas planavimo modulis abiem klientams | Tas pats Java skirstymas, aplink jį Spring transakcija | Deterministiniam rezultatui pakanka užduočių, intervalų ir ribų | Abi sąsajos gauna DB išsaugotą `SavedSchedule`. 39 II etapo branduolio atvejai, įskaitant vasaros laiką ir pertraukas iš abiejų pusių. |
| Keičiamas rikiavimas | Abi strategijos buvo II etape. III etape eilę parenka Spring konfigūracija | Alternatyvią eilę reikėjo įjungti veikiančioje programoje | Tomis pačiomis valandomis A/B pasikeičia į B/A. Atskiro rikiavimo eksperimento Git diff ir testai pateikti rezultatuose. |
| Tikros paskyros, rolės ir erdvės nustatymai | II etapo demo pasirinkimą papildė DB paskyros, JWT ir atskira dabartinė narystė | Telefonas turi priimti po APK surinkimo sukurtą paskyrą, o savininkas turi galėti atšaukti prieigą | `AccountHttpIT` per tikrą HTTP tikrina naują narį, dvi erdves ir atšaukimą su tuo pačiu žetonu. |
| Saugojimas PostgreSQL | Naujos lentelės papildo II etapo lenteles ir išlaiko sudėtinius raktus | Jau veikiančios užduotys ir grafikai turi išlikti | Pakėlus II etapo testinės bazės kopiją palyginta 16 senų eilučių ir perskaityta redaguota A. |
| Vietinis Docker Compose | API su statine sąsaja ir PostgreSQL su vardiniu tomu. Testai ir apkrova turi atskiras bazes | Vienam pristatymo kompiuteriui pakanka vietinio serverio | Viena paleidimo komanda, tikro žetono patikra po proceso perkrovimo ir naujas prisijungimas po abiejų paslaugų perkrovimo. |
| Android ir vietiniai priminimai | Java, XML, Retrofit ir vienas artimiausios sesijos priminimas. Įgyvendinimas perkeltas iš pradinio prototipo į III etapą | Abiem klientams reikėjo bendro prisijungimo bei API | Atskira spalio regresija ir bandymas su būsima sesija dokumentuoti gynimo gide. |
| Atmintyje skirstomas laikas, matuojamas visas perskaičiavimas | JUnit matuoja `calculate`, JMeter kviečia tikrą API su penkiomis paskyromis | Modulį ir išsaugojimo kainą galima stebėti atskirai | Abi faktinių matavimų serijos ir sąlygos pateiktos rezultatų lentelėje. |

## AI panaudojimas

„ChatGPT / Codex“ perskaitė užduotį, I etapo planą ir vietinį kodą, parengė prisijungimo bei narystės papildymus, Android klientą, testus ir šį gidą. Kuriant panaudotas esamas `Comparator` ir SQL nuosavybės filtrai. Atsisakyta atskiro mobiliojo planuoklio ir antro serverio. Codex susiejo nustatymų saugojimą su esama planuoklio patikra, kad abi įvestys turėtų vieną taisyklių šaltinį. Pirmą APK surinkimą sustabdė sutampantys dviejų Java tipų pavadinimai. Susiaurinus importus surinkimas ir scenarijus emuliatoriuje praėjo.

Codex atliko automatinius ir gyvus patikrinimus, išsaugojo realių atsakymų, Git diff bei matavimų rezultatus. Studento savarankiškas pasirengimas gynimui yra atskiras žingsnis. Planavimo metu veikia Java taisyklės.

Serverio klasių keliai prasideda `PsipND3/src/main/java/lt/dotask/`, integracinių testų – `PsipND3/src/test/java/lt/dotask/application/`, mobiliojo kliento – `android/app/src/main/java/lt/dotask/mobile/`. [Rezultatai ir vykdomos priemonės](irodymai/REZULTATAI.md) · [Gynimo gidas](GYNIMAS_III.md).
