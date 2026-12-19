# P Speed v26.06.26.5

**Package:** `com.patricknabil.pspeed`  
**APK:** `P Speed 26.06.26.5.apk`  
**Compatibility:** Android 10+ (minSdk 29)  
**Created by:** Patrick Nabil

---

## What's New in 26.06.26.5

### Signal Strength, Network Type & Location Accuracy
- **Real Mobile Signal & Dual-SIM Default Data Support:** Reads live Android telephony metrics for the active default data SIM, showing **4G RSRP / RSRQ / SINR** and **5G / 5G NSA SS-RSRP / SS-SINR** in dBm/dB (not just bars), operator name, and band/channel when provided by the phone, with `"Not available"` for any unreported field and updates throttled to at most once per second.
- **Accurate RSRP & RSSI Quality Scale:** Uses real dBm thresholds for Mobile (`> -80` Excellent, `-80..-90` Good, `-90..-100` Fair, `< -100` Poor) and Wi-Fi (`> -50` Excellent, `-50..-60` Good, `-60..-70` Fair, `< -70` Poor).
- **Real Wi-Fi Telemetry & Hidden-Name Fix:** Displays Wi-Fi RSSI (dBm), 2.4 / 5 / 6 GHz frequency band, channel, and link speed, and shows **"Name hidden"** with a **"Fix"** button when location permission or Location Services is off while keeping all other metrics working.
- **High-Accuracy Fused Location:** Uses Google Play Services Fused Location Provider (`PRIORITY_HIGH_ACCURACY`) when saving History or recording Coverage Map points, storing latitude, longitude, and accuracy in meters while rejecting fixes older than 30 seconds or worse than 50 m (waiting up to 10 seconds), prompting for Precise location on Coverage Map, and stopping updates when screens close or recording stops.
- **Complete History & Coverage Metadata:** Saves signal dBm, quality, network type, operator, band, location, accuracy, and time for every History and map point, and marks results as **"Network changed"** if the network type or data SIM switches during a test.

---

## ملاحظات الإصدار (العربية) — P Speed 26.06.26.5

- **إشارة الجوال الحقيقية ودعم الشريحتين:** قراءة القيم الحقيقية من شريحة البيانات الافتراضية، وعرض **RSRP وRSRQ وSINR** لشبكات 4G، و**SS-RSRP وSS-SINR** لشبكات 5G و5G NSA عبر `TelephonyDisplayInfo` مع المشغّل والنطاق/القناة وتحديث بحد أقصى مرة في الثانية وعرض "غير متوفر" لأي قيمة لا يوفّرها الهاتف.
- **جودة الإشارة الدقيقة وإشارة الواي فاي:** تصنيف جودة الجوال والواي فاي وفق قيم dBm الحقيقية، وعرض RSSI ونطاق التردد (2.4 / 5 / 6 GHz) والقناة وسرعة الرابط، وإظهار "الاسم مخفي" مع زر "إصلاح" عند غياب إذن الموقع أو إيقاف خدمات الموقع.
- **الموقع عالي الدقة والحفظ الكامل:** استخدام Fused Location Provider مع حفظ الإحداثيات والدقة بالأمتار ورفض القراءات الأقدم من 30 ثانية أو الأسوأ من 50 متراً والانتظار حتى 10 ثوانٍ، وطلب الموقع الدقيق لخريطة التغطية وإيقاف التحديثات فور الإغلاق، وحفظ كل تفاصيل الإشارة والموقع ووسم النتيجة بـ "تغيّرت الشبكة" عند تبدّل الشبكة أو شريحة البيانات أثناء الاختبار.
