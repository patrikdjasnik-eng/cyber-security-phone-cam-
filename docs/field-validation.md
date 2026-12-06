# Terénní ověření VeloScope
## Provoz
- Nord 4, stejná verze AR služeb, zopakovat scénář s chodníkem a asfaltovou vozovkou, kde bylo 0 rovin.
- Zapsat diagnostiku po 2, 5 a 15 s. Ověřit volbu skutečné vodorovné země a hranici fialové plochy.
- Ověřit stojící auto, jedoucí auto, souběžná vozidla, zakrytí, pohyb kamery a ztrátu sledování. Pro referenční test použít bezpečnou uzavřenou plochu, známou délku a čas. Odhad neoznačovat za radarové měření.
- Bez vhodných bodů nepřijímat měřítko. Bez Depth API zachovat klasické AR a ruční volbu.
- SPZ: klepnout na řádek jednoho vozidla, zkontrolovat kandidáta v HUD a opravit znaky před otevřením veřejného webu. Ověřit nečitelnou a částečnou značku, změnu režimu během OCR, ztracenou stopu. Žádné automatické webové dotazy ani ukládání RZ do historie.

## Návrh dalšího samostatného režimu: Materiál / Prostor
Toto není hotová implementace ani příslib přesnosti.
- Model klasifikace materiálů (dřevo, kov, sklo, plast, beton, keramika, kámen, textil, voda). Potřebujeme licenčně použitelný model, ověřený na lokálních fotografiích, možnost neznámé třídy a zobrazení pravděpodobnosti. Neodvozovat složení, druh slitiny či nosnost jen z RGB.
- Suchá vana či bazén: dva potvrzené 3D body na horní hraně a dně, vertikální rozdíl vůči gravitaci. Výsledek vyžaduje viditelné dno a metricky spolehlivá data. Testovat proti pásmu.
- Napuštěná nádoba: odlišit hloubku vody od vzdálenosti ke hladině. Lom světla, odlesky, zakalená voda a nestabilní dno znemožňují spolehlivé obecné AR měření. Korekce lomu je možná jen při známé geometrii, indexu lomu a nezávisle ověřené optické metodě. Bez potřebných vstupů zobrazit „nelze určit“, ne smyšlenou hloubku.
- Výstupy nepoužívat pro posouzení bezpečnosti koupání, skoků do vody ani nosnosti konstrukce.

## Ověření sestavení
`./gradlew :core:test :app:testDebugUnitTest :app:assembleDebug :app:lintDebug`
Tento dokument není potvrzení, že testy či sestavení proběhly.
