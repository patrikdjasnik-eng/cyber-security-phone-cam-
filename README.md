# VeloScope

Nativní pracovní APK pro Android: provoz, sklad, zvířata a prověření vozidel. Rozhraní česky, celý záběr kamery bez ořezu, fialové sledovací rámečky. ARM64, Android 8–16; zaměření na OnePlus Nord 4. Fyzické ověření na telefonu je ještě potřeba.

**Verze 0.2:** grafitové rozhraní s nativními ikonami, sbalitelným panelem a celou obrazovkou. CameraX má vlastní GPU náhled s požadovaným rozlišením 1920 × 1080; skutečná volba telefonu se zobrazuje v záhlaví. Analýza běží odděleně: 1280 × 720, případně 1920 × 1080 pro detail štítků, s hardwarovým fallbackem. Rámečky se převádějí mezi souřadnicemi obou streamů. Klepnutí ostří a měří světlo, dva prsty přibližují, nastavení nabízí expozici, mřížku a popisky. ARCore také kreslí přímo z kamerové textury; analytický obraz se převádí z YUV bez JPEG. Výkon a ostření vyžadují ověření na fyzickém telefonu.

**Verze 0.3:** přidává detekci osob a jízdních kol, převod souřadnic přes senzor a analýzu i při dočasně chybějícím zarovnání náhledu. V takovém případě rámečky a výběr kalibrace čekají na správný převod. Každá stopa ukazuje důvod chybějící rychlosti: kalibrace, mimo plochu, sběr vzorků, překrytí nebo nestabilita. „Diagnostika měření“ rozlišuje snímky kamery, dokončené analýzy, nulové detekce a konkrétní chyby. Asociace stop porovnává všechny kandidáty současně a při nejednoznačnosti zahodí rychlost.

**Verze 0.3.1:** telefon používá orientaci na výšku. Kamera je nahoře, posuvný panel výsledků pod ní a přepínání Sklad / Provoz / Vozidlo dole. Panel lze sbalit pro větší náhled; nastavení kamery i návrat z celé obrazovky jsou dostupné mimo posuvnou lištu. Formulář vozidla a výpis používají jednu stránku přes celou šířku. Zobrazení celého obrazu bez ořezu zůstává zachované.

**Verze 0.4:** výchozí režim Provoz kalibruje automaticky přes ARCore. Po krátkém pomalém pohybu telefonem vybere stabilní vodorovnou plochu pod kamerou, ukotví ji a zvýrazní fialově. Pro automatické měřítko nezadáváš rozměry ani čtyři rohy. Ruční záloha má vedení po rozích, přetahování s lupou, vrácení bodu, perspektivní mřížku a výslovné použití až po kontrole. Neplatný tah nezahodí ostatní body. Poslední rozměry se pamatují, poloha kalibrace se po změně kamery neobnovuje.

**Verze 0.4.1:** opravy stavů, kdy detekce běžela, ale nevznikla rychlost. Krátký výpadek projekce pozastaví výsledek a zachová platnou historii; při ztrátě měřítka nebo delším výpadku se historie zruší. Při nízkých FPS se upraví délka stopy a minimum vzorků. AR polohy se převádějí vůči stejnému ukotvení, společná oprava světových souřadnic ani sloučení stejné země do rodičovské roviny proto zbytečně nemažou stopu. Zelený/oranžový bod označuje dostupnou/chybějící metricky převedenou polohu nohou či kol. Diagnostiku lze kopírovat včetně FPS, platných poloh a důvodů blokování. Automatická kalibrace si při centimetrovém kolísání ponechává stejného kandidáta a hledá i viditelné sledované plochy mimo tři pomocné paprsky. Globální oprava výšky AR mapy nerestartuje časovač; po delším čekání se ukáže konkrétní stav a dostupná ruční záloha. Uživatel upřesnil, že se telefon zastavuje ve fázi kalibrace; fungování na jeho telefonu je ještě potřeba ověřit.

**Verze 0.5:** záložka **Příroda** používá podrobnější EfficientDet Lite2 INT8 (448 × 448, zabalený v APK; provoz si ponechává Lite0) a detekuje více zvířat najednou: pták, kočka, pes, kůň, ovce, skot, slon, medvěd, zebra a žirafa. Každá stopa má vlastní ID, fialový rámeček a po klepnutí obecnou informační kartu (skupina, potrava, popis, zdroj). Kategorie není potvrzený druh ani plemeno; věk, pohlaví, zdraví nebo majitel se neurčují. Všechny karty i model jsou v APK. Základní atlas je dostupný i bez detekce.

- **Příroda / Země:** stejná automatická AR nebo ruční kalibrace jako u provozu, rychlost jen uvnitř plochy při skutečném kontaktu tlapek / kopyt se zemí. U ptáků je projekce na zem ve výchozím stavu vypnutá; zapni „Ptáci v tomto záběru jsou na zemi“ pouze při skutečném kontaktu. Aplikace sama let od chůze spolehlivě nerozlišuje.
- **Příroda / Let:** CameraX bez hledání země, **upevněný telefon**, nepohybovat kamerou za ptákem. Každá ptačí stopa má svou ručně zadanou vzdálenost v kartě. Bez ní zůstane úhlový pohyb °/s. Při známé vzdálenosti se zobrazí **≈ km/h příčně**: úhlová rychlost × vzdálenost, pouze příčná složka, bez radiálního pohybu k telefonu / od něj. Není to skutečná 3D rychlost. Vzdálenost se neměří kamerou, průběžně ji ověřuj. Změna vzdálenosti zahájí nové vzorkování; ztracená stopa svou vzdálenost nepředá jinému ptákovi.

Optika letu je pouze odhad z ohniska a rozměrů senzoru, ne laboratorně změřená geometrie. Použije se při 1× a dostupných jednoznačných údajích objektivu; jinak rychlost zůstane nedostupná. Rotace a výřez analytického streamu se převádějí přes matici senzoru. V režimu Let se požaduje vypnutí optické i elektronické stabilizace. Gyroskop a lineární akcelerometr blokují odhad při zjištěném pohybu / nečerstvých údajích; **IMU nedokazuje nulový posun**, telefon musí být upevněný. Základní detekce na senzorech nezávisí. Malé vzdálené ptáky, rozmazání a překryvy může model minout. Není přidaný klasifikátor druhů ptáků. Na hostitelském CPU model rozpoznal samostatného psa a ptáka; ve společné fotografii dvou koček a dvou psů rozpoznal kočky, oba psy vynechal. Není to záruka rozpoznání každého zvířete ani test živé kamery. CSV pro Přírodu odděluje rychlost po zemi, odhad letu příčně, úhlový pohyb a zadanou vzdálenost; tyto hodnoty se neslévají.

**Verze 0.6:** přejmenování na **VeloScope**, vlastní abstraktní monogram V a adaptivní ikona včetně monochromatické varianty. Celé rozhraní používá souvislé plochy a seznamy s linkami, bez samostatných karet. Nová typografie, navigace, nastavení, formuláře a detaily. Textové akce v nástrojové liště dostávají prostor podle skutečné velikosti písma, ikony jsou centrované samostatné ovladače; nastavení a celá obrazovka mají vyhrazené místo. Dvouřádkový stav neskáče mezi výškami. Popisky objektů se krátí podle skutečné šířky a vyhýbají se stavu měření. Řádky detekcí zachovávají identitu při dalších snímcích, takže obnovení výsledků neruší klepnutí. Dlouhé podmínky měření jsou v samostatném dialogu. Balíček, databáze a formát dosavadních štítků zůstávají kvůli aktualizaci a zachování dat stejné.

Vývojová APK má balíček `cz.rabbithollow.field.preview` a název **VeloScope**. Se stejným podpisovým klíčem aktualizuje verzi 0.2 a zachovává její evidenci; vedle první verze se instaluje samostatně.

- **Sklad:** více čárových/QR kódů v jednom záběru, trvalá místní evidence unikátních hodnot, CSV, rozbor podporovaných GS1 AI, místní katalog zboží a evidence tiskáren. Stejný EAN na dvou kusech je jedna unikátní hodnota, ne automaticky dva kusy. ML Kit čte Data Matrix pouze uprostřed obrazu, jeden na snímek.
- **Provoz / pevná kamera:** EfficientDet Lite0 pro osoby, jízdní kola, auta, autobusy, nákladní auta a motocykly; vlastní ID, převod roviny země z obrazu do metrů, rychlost z reálných časů snímků. Telefon upevni, zadej skutečnou šířku/délku obdélníku a označ čtyři rohy po obvodu. Měří se jen uvnitř této plochy, podle spodního středu objektu (nohy/kola). Běžně je potřeba alespoň 5 platných poloh a 0,4 s v okně 2 s. Při pomalé analýze alespoň 3 polohy a 0,8 s v okně 3 s, s označením nízkých FPS; reakce na změnu rychlosti je pak pomalejší. Bez kalibrace funguje detekce, ale km/h se nevymýšlí. Zoom, objektiv, přerušení kamery nebo zjištěný pohyb kalibraci zruší. Samotné IMU neumí zachytit každé posunutí telefonu.
- **Provoz / Automaticky:** experimentální ARCore sledování pohybu kamery a automatické ukotvení roviny. Funguje i z pevného telefonu po počátečním zaměření. Kandidát musí být sledovaný alespoň 0,8 s a 6 vzorků; filtr hledá plochu alespoň 0,25 m², 0,45–3 m pod kamerou a zásah do 15 m. Jde o heuristiku, nikoli rozpoznání významu „silnice“: ověř zvýrazněnou zem a případně klepnutím vyber jinou rovinu. Rychlost se nepočítá mimo skutečně zmapovaný polygon. Při skutečné ztrátě sledování nebo skoku vůči ukotvení se historie zruší a kalibrace obnoví. Vzdálenost, zakrytí nohou/kol, drift, sklo a členitá silnice mohou výsledek znehodnotit. Nejde o ověřený policejní rychloměr. Nord 4 podporuje ARCore, ale existuje [hlášení problémů s OxygenOS 16](https://github.com/google-ar/arcore-android-sdk/issues/1791).
- **Vozidlo:** nepřipojený HTTPS konektor podle VIN/SPZ, oddělení nenalezeného záznamu od chyby, místní cache výpisů. Žádné smyšlené registry ani automatické přístupy do Cebia. Skutečná data a oprávnění poskytuje připojený systém.

**Offline:** model detekce osob/vozidel/zvířat, offline karty i model čtení kódů jsou uvnitř APK. Ruční kalibrace, kamera, výpočty, místní katalog a CSV nepotřebují internet. Pro automatické AR připrav před odchodem offline Služby Google Play pro AR včetně profilu zařízení; první příprava může potřebovat internet ([oficiální postup ARCore](https://developers.google.com/ar/develop/java/enable-arcore)). Samotné stažení APK instalaci AR služeb nezaručuje. Pokud AR nefunguje, zůstává ruční režim. Nová historie vozidla a nové cenové údaje vyžadují internet; uložené karty mají datum načtení.

**Zboží:** ručně evidovaný výrobce/dodavatel/distribuce mají vlastní zdroj. Tlačítko „Dohledat online“ načítá dostupné potraviny z [Open Food Facts](https://world.openfoodfacts.org/) a jednotlivá cenová hlášení z [Open Prices](https://prices.openfoodfacts.org/) (ODbL, komunitní data). Značka není automaticky výrobce, prodejní země není distribuční cesta. Ceny z různých měn či jednotek se neslévají v domnělou tržní cenu. Starší cache se při chybě zdroje zachová.

**Tiskárna:** běžný EAN/SSCC neobsahuje model ani rok výroby tiskárny. Vlastní QR může obsahovat `{"schema":"rabbithollow.label.v1","productCode":"8594000000006","printerId":"SKLAD-01"}`. Výrobce/model/rok se pak dohledá v ručně vedené evidenci se zdrojem. GS1 datum výroby znamená výrobu zboží, ne tiskárny. Úplná validace všech pravidel GS1 není součástí tohoto základu.

## Sestavení

JDK 21, Android SDK 35 / Build Tools 35.0.0, Python 3, první sestavení s internetem. V Android Studiu otevři kořen projektu a nastav Gradle JDK 21. Případně:

```bash
python scripts/prepare_model.py
./gradlew :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

Windows: `python scripts/prepare_model.py`, potom `gradlew.bat :core:test :app:lintDebug :app:assembleDebug`.

APK: `app/build/outputs/apk/debug/app-debug.apk`. Instalace: `adb install -r app/build/outputs/apk/debug/app-debug.apk`. APK je vývojová, automaticky podepsaná debug klíčem. Kamera se používá pouze při otevření skeneru, provozu nebo přírody; aplikace nemá službu běžící na pozadí. Katalogy/etikety jsou v soukromé SQLite databázi, export pouze do uživatelem vybraného souboru.

Volitelná kontrola skutečného detektoru na vlastních fotografiích: s Python balíčky `mediapipe==0.10.32 Pillow numpy` spusť `python scripts/verify_motion_model.py --case auto.jpg car --case lide.jpg person`; pro přírodu `python scripts/verify_motion_model.py --model animals --case pes.jpg dog --case ptak.jpg bird --case zvirata.jpg cat,dog`. Fotografie zůstávají místní. Jde o ověření modelu na CPU, nikoli kamery nebo přesnosti rychlosti na telefonu.

## Konektor vozidel

V APK nastav konečnou HTTPS adresu vlastního backendu a dočasný bearer token mobilního uživatele. Token je jen v paměti, nikoli v repozitáři nebo záloze. Backend zajišťuje autentizaci, oprávnění, audit a vazbu na skutečného poskytovatele dat. Přístup k vlastníkovi je podle oprávnění zdroje; běžné komerční výpisy osobní údaje soukromých vlastníků neposkytují.

`POST <nastavený-endpoint>`, hlavička `Authorization: Bearer …`, JSON:

```json
{"type":"vin","identifier":"WVWZZZ1JZXW000001","reason":"testovací případ"}
```

Kontrakt odpovědi (pouze příklad formátu, ne skutečný výpis):

```json
{"status":"found","source":"Firemní testovací systém","as_of":"2026-12-03","vehicle":{"make":"TEST","model":"DEMO","year":2020,"fuel":null,"odometer_km":null,"inspection_valid_to":null,"accidents":null,"stolen":null,"owner_type":null,"owner":null}}
```

Nenalezeno: `{"status":"not_found","source":"…","as_of":"…"}`. Chybějící údaje mají `null`, nikoli domnělé „v pořádku“. Při změně poskytovatele smaž staré uložené výpisy.

### Experiment: teplotní štítek pro dílnu

V nabídce aplikace otevři **Teplotní štítek · experiment**. Vyber fotografii
skutečného termocitlivého kontaktního štítku, klepni do barevného políčka
a přiřaď známou teplotu z nezávislého kontaktního měření. Zopakuj to pro
alespoň dvě rozlišitelné barvy stejného typu štítku (nejvýše osm referencí).
Potom vyber fotku kontrolovaného štítku a porovnej vzorek s kalibrací.

Pracuj pod stejným rozptýleným osvětlením, bez blesku, odlesků a filtrů.
Výsledek je orientační shoda barvy s referencí, nikoli nově změřená teplota,
interpolace, termovize nebo náhrada teploměru. Při nejasné barvě nebo chybějící
shodě se výsledek neukáže. Jde o vývojový náhled, nepoužívej ho pro bezpečnostní
rozhodnutí. Fotografie a kalibrace se neodesílají ani neukládají aplikací;
reference zaniknou zavřením dialogu.

## 0.6.1

- **Provoz:** fialová plocha je vidět i při ruční kalibraci. Indikátor na obrazu a stav pod kamerou odlišují chybějící kalibraci, zarovnání, plochu mimo záběr, objekt mimo plochu, sběr bodů a orientační výsledek. Po ztrátě použitelné plochy se staré km/h skryjí. Tlačítko **Ruční nastavení** otevře záložní postup z AR přímo.
- **Sklad:** zapni **Rozpoznávat potraviny online po skenu** pro dohledávání běžného EAN/UPC v Open Food Facts. Výchozí stav je vypnuto. Katalogu se odesílá pouze kód výrobku, ne snímek ani plný obsah etikety. U nalezeného zboží se jméno ukáže v seznamu a klepnutím otevřeš složení a výživové údaje. Ruční dohledání funguje z detailu zboží. Cena je samostatný dotaz.
- **Potraviny:** zobrazuje se pouze to, co eviduje veřejný katalog pro přesný GTIN. Chybějící hodnoty nejsou nuly. Údaje mohou být neaktuální; při alergii se řiď obalem. Je-li v katalogu nejasná jednotka 100 g / 100 ml, ověř ji na obalu.
- **Vzhled:** nový adaptivní a monochromatický monogram, nové tmavé plochy, viditelnější navigace a sjednocené dialogy. Rozhraní zůstává na výšku, bez oddělených karet.
- **Instalace:** běžný preview build má původní ID `cz.rabbithollow.field.preview` a pro aktualizaci musí být podepsán stejným klíčem jako 0.6.0. Volitelné `:app:assembleDebug -PsideBySidePreview=true` vytvoří samostatný `cz.rabbithollow.field.preview.next` (v telefonu **VeloScope 0.6.1 Preview**), který funguje vedle 0.6.0 bez přepsání aplikace nebo jejích dat. Nemá přístup ke staré databázi.


## 0.7.0 Preview — Vision Lab

V dolní navigaci otevři **Vision**. Po povolení kamery nepotřebuješ API klíč ani ruční nastavení modelu.

- **Objekty:** lokální EfficientDet, latinské OCR, barva středu (HEX), relativní jas 0–255 a kontrast. Nejde o luxmetr.
- **Prostor:** automatický ARCore/Depth zásah do povrchu v centru obrazu; metrický odhad vzdálenosti. Úsečka mezi 40–60 % šířky obrazu se zobrazí pouze při zásazích na stejné sledované AR rovině. Není to automatický rozměr celého objektu. Pokud AR není dostupné, aplikace se vrátí do režimu Objekty. Instalaci systémových AR služeb může být nutné potvrdit.
- **MicroMotion:** porovnává středový výřez 64 × 64 px mezi po sobě jdoucími analyzovanými snímky. Vypočítá posun v px a px/s, odmítá nízký kontrast, nejednoznačnou shodu, změnu osvětlení a neplatné časové intervaly. Vyžaduje upevněný telefon; posun kamery od pohybu předmětu sám neoddělí. Nejde o měření vibrací v mm, frekvence ani zesílené video.
- **Materiály:** model ML Kit Image Labeling zabalený v APK (17.0.9), vyhodnocení centrální poloviny obrazu, nejvýše tři podporované vizuální kandidáty se skóre alespoň 0,65. Zahrnuje např. kov, textil, kůži, papír, bavlnu, vlnu, porcelán, cihlu, asfalt, kámen, písek, zeminu a led. Skóre není ověřená pravděpodobnost ani chemická analýza; sklo, dřevo a plast nejsou samostatné podporované třídy tohoto modelu. Bez vhodného kandidáta zobrazí nedostupný výsledek.

Model a seznam tříd: https://developers.google.com/ml-kit/vision/image-labeling/label-map

Nové výpočetní testy pokrývají první snímek, nulový pohyb, posun o dva pixely, nízký kontrast, dlouhý interval a změnu osvětlení. Kompilace Androidu a měření na fyzickém telefonu vyžadují další ověření. Plocha, objem, 3D rekonstrukce, segmentace, metrická analýza vibrací a plnohodnotný materiálový model nejsou součástí tohoto preview.
