# Ověření verze 1.4.0

Datum: 13. 12. 2026

- `:core:test` — úspěšně.
- `:app:lintDebug` — úspěšně.
- `:app:assembleDebug` a `:app:assembleRelease` — úspěšně.
- `:app:connectedDebugAndroidTest` — 28/28 testů úspěšně na Android 15 emulátoru (AVD API 35).
- Release APK má stejný podpisový certifikát jako APK 1.3.0; aktualizace zachovává podpis pro instalaci přes existující aplikaci.
- APK 1.4.0 bylo nainstalováno přes ADB na připojený telefon Xiaomi 24090RA29G. Android potvrzuje `versionName=1.4.0`, `versionCode=5`.

Instrumentační testy ověřují exportní průběh, plán a chování služby v automatizovaném zařízení. Neověřují dlouhodobé obnovení mikrofonu při zamknutém displeji na fyzickém telefonu. HyperOS a omezení Androidu pro spuštění mikrofonu z pozadí mohou vyžadovat ruční klepnutí na oznámení.
