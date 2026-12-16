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

Verzija: `versionName`/`versionCode` u `app/build.gradle` (povećati `versionCode` pri svakom izdanju).

## Podaci
APK ima vlastitu bazu, odvojenu od web verzije u pregledniku. Prenos: u staroj aplikaciji
⋮ → "Backup svih kontrola", u novoj ⋮ → "Vrati iz backupa".
