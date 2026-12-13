# MultiClone (NewBlackbox çekirdeği üzerinde) — DERLENMEMİŞ, CİHAZDA TEST EDİLMEMİŞ

Derleme: Android Studio, JDK 21, SDK 35, NDK 29.0.13846066 ile aç → Gradle sync → `./gradlew assembleDebug`
(release yerine debug: proguard kuralları test edilmedi). Çıkan `BlackBox_*universal*.apk` kurulur.
Not: host targetSdk=28 (BlackBox gereği). Play Store'a uygun değil, yan yükleme içindir.

Kullanım: MultiClone aç → "Oyun ekle" (APK/APKS/XAPK) → tüm dosya erişimi izni ver → bölmelerde ▶.
Oyun 1. klonda kaynakları indirince tüm klonları durdur → "Kaynak paylaş" → klonları yeniden başlat.

## Çekirdek
NewBlackbox (Apache-2.0, github.com/ALEX5402/NewBlackbox). Her klon = BlackBox kullanıcısı 0..3
(ayrı veri/SharedPreferences/hesap), ayrı süreç. Çekirdekte iki yama:
1. `ActivityStack.startActivityInNewTaskLocked`: `mc_display_id` ekstrası varsa aktiviteyi o VirtualDisplay'e açar.
2. `IO.cpp addRule`: `/shared/blobs/` hedefli kural en öne eklenir (dosya düzeyinde yönlendirme dizin kurallarını geçsin).

## Bilinmeyenler / sınırlamalar (test edilmedi)
- Derlenmedi. Özellikle ARSCLib 1.3.8 / apksig API'leri ve BlackBox sürüm uyumu derlemede çıkabilir.
- VirtualDisplay'e başlatma ve dokunma köprüsü (yayın + dispatchTouchEvent) Unity'de doğrulanmadı. `PUBLIC | OWN_CONTENT_ONLY` kullanılır; MediaProjection izni istenmez. Cihaz `FEATURE_ACTIVITIES_ON_SECONDARY_DISPLAYS` sunmuyorsa klonlar dört panele açılamaz.
- Android 12 dahil sürüm/üretici bazında hidden-API ve exec kısıtları çekirdeği bozabilir.
- APKS: split'ler birleştirilip YENİDEN İMZALANIR (orijinal imza kalmaz). Oyun imza/bütünlük kontrolü yapıyorsa çalışmayabilir. Tek APK değiştirilmeden kurulur.
- Asset-pack (asset-slices) paketleri birleştirmede hata verebilir; hata mesajı arayüzde görünür.
- Ortak kaynak: ≥50 MB, 30 saniyedir değişmemiş dosyalar adaydır (≥400 MB birinci, ≥50 MB ikinci seviye). Paylaşım yalnızca diğer klonlarda aynı yol mevcutsa SHA-256 eşleşmesi zorunlu tutar; diğer klonlarda eksik dosyalar tek kaynaktan yönlendirilir. Hesaba özel dizin ve dosya tipleri elenir. Blob salt-okunurdur; orijinal dosyalar silinmez.
  Yönlendirme kuralları cihazda doğrulanmadı.
- FPS sınırı (aktif 10–15 / pasif 5) YOK: oyun içine müdahale etmeden güvenilir uygulanamaz. Yalnızca düşük çözünürlük (pane genişliği/yüksekliğinin x0.5'i) uygulanır.
- Ses kontrolü yok.
- Oyunun kullanım koşulları çoklu hesabı kısıtlıyor olabilir.

## Telefondaki "APK Builder" neden derlemedi
Manifest'teki 300+ göreli sınıf adı (.proxy.ProxyActivity$P0 vb.) Bcore paketine (top.niunaijun.blackbox) ait;
APK Builder bunları uygulama paketine (…blackboxa) göre çözdü. Adlar artık tam nitelikli. Ayrıca targetSdk=28 sabitlendi.
Bcore NDK (C++), AIDL ve annotation-processor gerektirir; telefon üstü derleyiciler bunları genelde yapamaz.
Güvenilir yol: bilgisayarda Android Studio veya GitHub Actions (.github/workflows/build.yml): repoya yükle → Actions → Build APK → artifact.
