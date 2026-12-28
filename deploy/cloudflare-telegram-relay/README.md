# رله‌ی تلگرام XNET با Cloudflare Worker

سرور ایران به `api.telegram.org` نمی‌رسد؛ این Worker درخواست ربات را از
سرور پنل می‌گیرد و به تلگرام می‌رساند. توکن ربات در Worker ذخیره نمی‌شود
و فقط در مسیر درخواست از سرور می‌آید. هدر `X-Relay-Secret` جلوی استفاده‌ی
عمومی از رله را می‌گیرد.

## ساخت Worker

1. در Cloudflare وارد **Workers & Pages** شوید و **Create Worker** را بزنید.
2. نام را `xnet-telegram-relay` بگذارید و Deploy کنید.
3. در **Edit code** محتوای `worker.js` همین پوشه را جایگزین کنید و Deploy کنید.
4. در **Settings → Variables and Secrets** یک Secret به نام `RELAY_SECRET`
   بسازید؛ مقدارش یک رشته‌ی تصادفی بلند باشد:
   `openssl rand -hex 32`
5. آدرس Worker را بردارید، مثل:
   `https://xnet-telegram-relay.<account>.workers.dev`

## تنظیم روی سرور پنل

در `/etc/vpn-panel/env` این‌ها را بگذارید (توکن و سکرت را در چت نفرستید):

```bash
TELEGRAM_API_BASE=https://xnet-telegram-relay.<account>.workers.dev
TELEGRAM_RELAY_SECRET=<همان مقدار RELAY_SECRET>
TELEGRAM_CHANNEL_ID=@xnet3
TELEGRAM_ADMIN_CHAT_ID=<شناسه عددی چت ادمین>
```

`TELEGRAM_BOT_TOKEN` از قبل فقط روی سرور است. شناسه‌ی عددی چت ادمین را از
ربات `@userinfobot` بگیرید؛ اول یک پیام به `@xnetservice_bot` بدهید تا
ربات بتواند به شما پیام بفرستد.

## تست

```bash
set -a; . /etc/vpn-panel/env; set +a
curl -s -H "X-Relay-Secret: $TELEGRAM_RELAY_SECRET" \
  "$TELEGRAM_API_BASE/bot$TELEGRAM_BOT_TOKEN/getMe" \
  | python3 -c "import json,sys; d=json.load(sys.stdin); print(d.get('ok'), d.get('result',{}).get('username'))"
```

خروجی درست: `True xnetservice_bot`

بعد از دیپلوی پنل، هشدار سلامت فقط هنگام تغییر وضعیت ارسال می‌شود:
خطا یا سالم‌شدن Guard/PasarGuard، ظاهرشدن کاربر پولی صفرکانفیگ و
بیشترشدن اشتراک‌های خطادار. اجرای اول فقط وضعیت پایه را ذخیره می‌کند.
