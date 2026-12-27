# كونكتور دفتري (Claude)

سيرفر MCP صغير على Cloudflare Workers (الخطة المجانية) بيخلي Claude يقرا دفتري ويضيف ويعدّل لما تطلب.

## البيانات بتمشي إزاي

```
الموبايل  <->  ملف المزامنة في مساحة التطبيق على Google Drive بتاعك  <->  السيرفر  <->  Claude
```

- السيرفر مش بيخزن نسخة من بياناتك. بيقرا الملف وقت الطلب بس.
- المتخزن عنده تصريح جوجل، ومتشفّر (ما يتفتحش غير بتوكن Claude).
- أرقام التليفونات وجهات الاتصال ما بتترجعش لـ Claude.
- الدخول لحساب جوجل المكتوب في `ALLOWED_EMAIL` بس، والطلب لازم يكون من Claude.
- كل تعديل بيتسجل في `claude-journal.json` على نفس الـ Drive، وتقدر ترجّع آخر واحد.

## التشغيل (مرة واحدة)

1. حساب Cloudflare مجاني، وبعدين
   `Workers & Pages -> Create -> Import a repository`
   واختار الريبو ده، و `Root directory` تكون:

   ```
   daftari-connector
   ```

2. في Google Cloud (مشروع `daftari-515600`):
   `APIs & Services -> Credentials -> Create credentials -> OAuth client ID -> Web application`
   والـ `Authorized redirect URI` يبقى عنوان السيرفر وبعده:

   ```
   /callback
   ```

   واتأكد إن `Google Auth Platform -> Audience` مكتوب فيه `In production` (لو `Testing` التصريح بيقع كل 7 أيام).

3. في Cloudflare: `Settings -> Variables and Secrets` وضيف التلاتة كـ Secret:

   ```
   GOOGLE_CLIENT_ID
   GOOGLE_CLIENT_SECRET
   ALLOWED_EMAIL
   ```

4. في Claude على المتصفح: `Settings -> Connectors -> Add custom connector`، والعنوان هو عنوان السيرفر وبعده:

   ```
   /mcp
   ```

## للمطور

```
npm ci
npm test
```

الاختبارات بتقارن أرقام السيرفر بدوال التطبيق نفسه، وبتعمل دورة الربط كاملة على جوجل وهمي. لو أقسام المصاريف في التطبيق اتغيرت شغّل `npm run cats`.
