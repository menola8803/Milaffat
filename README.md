# Milaffat · ملفات

Reklamfri filhanterare för Android. Inga annonser, ingen spårning, öppen källkod.

**Developer: Shakoor**

## Ladda ner
Varje bygge finns under fliken **Actions** (artefakten *Milaffat-…*). Versioner med en tagg `v1.2.3` läggs under **Releases**.

## Funktioner (version 1, kärnan)
- Trädvy med två paneler: den aktiva panelen visas med brödsmulor och den andra som en smal flik med pil för kopieringsriktningen. På breda skärmar visas båda sida vid sida.
- Kopiera, flytta, ta bort, byt namn, ny mapp/fil, markera flera, dela, detaljer, sök
- Visa dolda filer, sortering (namn, ändelse, storlek, datum), mappar först, tre radhöjder
- Dag- och nattläge (Auto/På/Av)
- Svenska, engelska och arabiska med fullt höger-till-vänster-läge
- Animerad startbild
- ZIP: skapa och packa upp
- Inbyggd bildvisare (svep, zoom, rotera), PDF-läsare (zoom, nattläge) och textredigerare (radnummer, sök och ersätt)
- Miniatyrer för bilder och video i trädet
- Musikspelare: liten panel längst ner med föregående, spela/pausa, nästa och tidslinje. Spelar vidare i bakgrunden med kontroller i aviseringen
- Videospelare: bild, tidslinje att spola i, föregående/nästa, hastighet, helskärm och listan med videor i mappen
- Inbyggd visare för Word-dokument (.docx): rubriker, fet/kursiv, listor, tabeller och bilder
- Uppdatering i appen: Om Milaffat › Sök efter uppdatering (även automatiskt en gång om dagen)
- WiFi-delning: öppna telefonens filer i datorns webbläsare (PIN, QR-kod, ladda upp och ner, endast läsning)

Resten av designen (TV, nätverk, lagringskarta m.m.) kommer i kommande versioner.

## Tester
Varje bygge kör enhetstester och sedan hela appen på en Android-emulator (bläddra, alla visare, kopiera, ny mapp, byt namn, ZIP, ta bort, sök, inställningar, mörkt läge, arabiska, WiFi-servern). En APK släpps bara om allt är grönt.

## Bygga
Kotlin + Jetpack Compose, minSdk 26.

```
./gradlew assembleDebug
```

Release-APK:n signeras av GitHub Actions med hemligheterna `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` och `KEY_PASSWORD`. Nyckeln finns aldrig i repot.
