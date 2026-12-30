# youtube-updater

אפליקציית אנדרואיד קטנה ל-head unit ברכב (אנדרואיד 12, ללא root) שמנטרת גרסאות
חדשות של **YouTube Morphe** ו-**MicroG RE** ב-GitHub, שולחת התראה, ומאפשרת
להוריד ולהתקין את הגרסה החדשה מתוך האפליקציה — בלי להיכנס לדפדפן.

## מה זה עושה

- בודק ברקע **כל 6 שעות** (WorkManager) אם יצאה גרסה חדשה.
- שולח **התראה** כשיש עדכון (פעם אחת לכל גרסה).
- מתוך האפליקציה: הורדת ה-APK (עם אימות SHA-256) והתקנה דרך מתקין המערכת.
- אפשר לעדכן כמה אפליקציות ברצף, או ללחוץ **עדכן הכל**. עד שתי הורדות רצות
  במקביל, וההתקנות רצות אחת אחרי השנייה. "עדכן הכל" כולל רק אפליקציות מותקנות.
- כל כרטיס מציג את השלב: בתור, מוריד, ממתין לאישור, מתקין, הותקן או נכשל.
- באנדרואיד 12 ומעלה, עדכון של אפליקציה שהותקנה דרך המעדכן יכול לעבור בלי חלון
  אישור. אנדרואיד מחליט; בהתקנה ראשונה ובעדכון של המעדכן עצמו החלון תמיד מופיע.

## מקורות העדכון

| אפליקציה | מאגר | Asset |
|----------|------|-------|
| YouTube Morphe | `j-hc/revanced-magisk-module` (סריקת releases) | `youtube-morphe-v<ver>-all.apk` |
| YouTube Music Morphe | `j-hc/revanced-magisk-module` (סריקת releases) | `music-morphe-v<ver>-<abi>.apk` |
| MicroG RE | `MorpheApp/MicroG-RE` (`releases/latest`) | `microg-<ver>-icon-<abi>.apk`, ואם אין: `microg-<ver>.apk` |
| Gboard Patches | `YogevBokobza/gboard-morphe-builder` (`releases/latest`) | `gboard-patches-v<ver>-arm64-v8a.apk` |

כש-j-hc בונה מחדש את אותה גרסת אפליקציה עם patches חדשים, האפליקציה מזהה את זה
לפי תאריך ה-release מול זמן ההתקנה, ומציגה "בילד חדש לאותה גרסה".

Gboard Patches נבנה ב-[gboard-morphe-builder](https://github.com/YogevBokobza/gboard-morphe-builder)
מה-patches של [jasonwu1994/Gboard-patches](https://github.com/jasonwu1994/Gboard-patches).
arm64-v8a בלבד.

מוגדרים ב-`app/src/main/java/com/yogev/youtubeupdater/data/UpdateSource.kt`.

### אימות שם ה-package של YouTube Morphe

ברירת המחדל היא `app.revanced.android.youtube`. אם באפליקציה הגרסה המותקנת מוצגת
כ"לא מותקן" למרות שהיא מותקנת — שם ה-package שונה. בדוק אותו במכשיר
(הגדרות ← אפליקציות ← YouTube Morphe) ועדכן את `packageName` של `YOUTUBE` בקובץ הנ"ל.

### מעבר ל-MicroG 8

בגרסה 8.0 השתנה שם ה-package של MicroG מ-`app.revanced.android.gms`
ל-`app.morphe.android.gms`. לאנדרואיד אלה שתי אפליקציות שונות, ולכן גרסה 8 מותקנת
לצד 7.x ולא מחליפה אותה.

- YouTube Morphe ו-YouTube Music Morphe עם patches 2.8.0 ומעלה משתמשים ב-MicroG 8.
  גרסאות ישנות יותר עדיין צריכות את 7.x.
- המעדכן מציע להסיר את 7.x רק אחרי ש-8 מותקן ושתי האפליקציות (אם הן מותקנות)
  מעודכנות. אם יש לך אפליקציות אחרות שמשתמשות ב-MicroG 7, אל תסיר אותו.
- ייתכן שיהיה צורך להתחבר שוב לחשבון Google.

## בנייה אוטומטית והפצה (GitHub Actions)

הבנייה רצה בענן — אין צורך ב-Android Studio מקומי.

1. צור repo חדש בשם `youtube-updater` ודחוף אליו את הקוד:
   ```bash
   git remote add origin https://github.com/<user>/youtube-updater.git
   git push -u origin main
   ```

2. צור keystore לחתימה (פעם אחת). חתימה יציבה נדרשת כדי שהמעדכן יוכל לעדכן את עצמו:
   ```bash
   keytool -genkeypair -v -keystore release.jks -keyalg RSA -keysize 2048 \
     -validity 10000 -alias youtube-updater
   ```

3. המר את ה-keystore ל-base64:
   - Linux/macOS: `base64 -w0 release.jks`
   - Windows PowerShell:
     `[Convert]::ToBase64String([IO.File]::ReadAllBytes("release.jks"))`

4. ב-GitHub: **Settings → Secrets and variables → Actions**, הוסף:
   - `KEYSTORE_BASE64` — הפלט מסעיף 3
   - `KEYSTORE_PASSWORD` — סיסמת ה-keystore
   - `KEY_ALIAS` — `youtube-updater`
   - `KEY_PASSWORD` — סיסמת המפתח

   > אם לא מגדירים secrets, הבנייה עדיין עובדת אבל חותמת ב-debug key
   > (טוב לבדיקה ראשונה; לא מאפשר עדכון-עצמי חלק בהמשך).

5. פרסם גרסה כדי להפעיל בנייה + Release:
   ```bash
   git tag v1.0.0
   git push origin v1.0.0
   ```
   ה-APK יופיע תחת **Releases** (וגם כ-artifact של ה-workflow).

## התקנה על ה-head unit

1. הורד את ה-APK מדף ה-Releases והתקן.
2. באנדרואיד תתבקש לאשר "התקנה ממקורות לא ידועים" עבור האפליקציה — אשר.
3. פתח את האפליקציה, לחץ **בדוק עכשיו**, ולכל אפליקציה עם עדכון לחץ **עדכן**.

## הגדרות (בתוך האפליקציה)

- **GitHub Token** (אופציונלי) — מעלה את מגבלת הבקשות ל-GitHub (60/שעה ללא token).
- **כלול pre-release** — כבוי כברירת מחדל.

## מגבלות ידועות

- התקנה ראשונה של כל אפליקציה דורשת אישור בחלון של המערכת.
- Play Protect יכול לפתוח חלון משלו באמצע ההתקנה. אנדרואיד לא מדווח על כך למעדכן,
  ולכן הכרטיס ממשיך להציג "מתקין…" עד שעונים בחלון.
- אם אנדרואיד סוגר את המעדכן באמצע הורדה, צריך ללחוץ שוב על **עדכן**.
- עדכון-במקום (בלי איבוד דאטה) עובד כל עוד החתימה של הבילד החדש זהה למותקן —
  מתקיים כי j-hc ו-MorpheApp חותמים עקבי בין בילדים.
