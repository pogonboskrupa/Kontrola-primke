# Android aplikacija (APK)

Omotač oko web aplikacije: cijela aplikacija (`index.html`, `vendor/`, `icons/`) je **unutar APK-a**,
pa radi potpuno offline i bez interneta. Nema INTERNET dozvole - podaci ostaju na uređaju.
Android 10 ili noviji.

## Šta dodaje preko web verzije
- Fotografije: kamera i galerija
- PDF / Word / CSV / backup se snimaju u **Preuzimanja** (PDF i Word se odmah otvore)
- Štampaj (Android štampa), dijeljenje brojeva pločica (Viber, WhatsApp...), dugme Nazad

## Gradnja
Potrebni: JDK 17+, Android SDK (platform 34, build-tools 34.0.0).

    export ANDROID_HOME=/putanja/do/sdk
    cd android
    ./gradlew assembleRelease          # APK: app/build/outputs/apk/release/app-release.apk

Web fajlovi se kopiraju iz korijena repozitorija pri svakoj gradnji (nema duple kopije).
Za potpisan APK postavite `KP_KEYSTORE` (putanja do .jks, alias `kontrola`) i `KP_STOREPASS`;
bez toga se potpisuje debug ključem. **Ključ nikad ne stavljati u repozitorij** - bez istog
ključa novi APK se ne može instalirati preko stare verzije.

## Novo izdanje
1. `index.html`: povećati `APP_VERZIJA` (odatle je čita i `app/build.gradle`)
2. `app/build.gradle`: povećati `versionCode`; `sw.js`: povećati `VERSION`; `manifest.json`: `version`
3. Izgraditi potpisan APK i kopirati ga u `apk/Kontrola-primke.apk` (u korijenu repozitorija)

U aplikaciji: Postavke → **Ažuriraj aplikaciju** / **Skini APK fajl**. APK nema INTERNET dozvolu, pa
obje stavke otvaraju web verziju u pregledniku (`?apk=<verzija na telefonu>`), a ona preuzima APK.

## Podaci
APK ima vlastitu bazu, odvojenu od web verzije u pregledniku. Prenos: u staroj aplikaciji
Postavke → "Backup svih kontrola", u novoj Postavke → "Vrati iz backupa".
