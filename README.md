# LuxMed reservator

Watches the LuxMed Patient Portal for visit slots that free up (e.g. after a cancellation)
and books it (or just sends a Telegram message) when one matches your filters.

Each person runs their own copy with their own `.env` (LuxMed credentials + Telegram chat).

> Unofficial. It uses the same internal JSON calls as the portal's web UI, which can change without notice.
> LuxMed locks accounts that poll too often (1 day the first time, until you call support the second time),
> so keep `WATCH_POLL_INTERVAL` at a few minutes.

## Quick start (Docker)

Do this once per laptop. Every command runs in Terminal inside the project folder
(`cd ~/Work/Projects/luxm-res`).

1. **Install Docker Desktop** (https://www.docker.com/products/docker-desktop/) and start it.
2. **Fill in `.env`** (copy it from `.env.example`). You need at least `LUXMED_LOGIN`, `LUXMED_PASSWORD`,
   `TELEGRAM_BOT_TOKEN` and `TELEGRAM_CHAT_ID`. Leave the `WATCH_*` lines for now.
3. **Log in once.** LuxMed e-mails a code the first time it sees a new device. Type it when asked:
   ```bash
   docker compose run --rm -it -e APP_MODE=login reservator
   ```
   It ends with `Login OK`. The session is saved in `./data`, so you won't need a code again.
4. **Look up the ids** for what you want to watch:
   ```bash
   docker compose run --rm -e APP_MODE=dictionary reservator
   ```
   Kraków is city `3`. Find your specialty in the `SERVICES` output and put its `id` into
   `WATCH_SERVICE_VARIANT_ID` (and `WATCH_CITY_ID=3`). Run the same command again to list clinics and
   doctors; copy the ones you want into `WATCH_FACILITY_IDS` / `WATCH_DOCTOR_IDS` (optional).
   Set `WATCH_TIME_OF_DAY` and the dates if you like.
5. **Start watching:**
   ```bash
   docker compose up -d --build
   docker compose logs -f        # Ctrl+C stops following the log, not the app
   ```
   You get a Telegram message when it starts. With `AUTOBOOK_ENABLED=true` it books the earliest
   matching visit that is covered by your package (`AUTOBOOK_MAX_PRICE=0`), tells you on Telegram,
   and stops. With `false` it only sends alerts.
6. **Stop it:** `docker compose down`. After changing `.env`, run step 5 again.

## Controlling it from Telegram

Open your bot's chat and send **/start**. The bot walks you through five steps with buttons:
what kind of visit (browse categories or just type a word like `dermatolog`), clinics, doctors,
time of day and how far ahead, then **Start watching**. Only your own chat (`TELEGRAM_CHAT_ID`) is answered.

Useful commands later (also in the Telegram "/" menu):

| Command | What it does |
|---|---|
| `/status` | what it's watching, last check, pause/start buttons |
| `/setup` | run the guided setup again |
| `/service`, `/clinics`, `/doctors`, `/time`, `/dates` | change one thing (`/dates 20.12 10.01` for exact dates) |
| `/autobook`, `/maxprice 0` | switch between booking and alerts only; price limit |
| `/go`, `/stop` | start, pause |

After a successful booking the bot pauses; send `/go` to hunt for another visit.
Settings changed in Telegram are saved to `data/watch.json` and win over the `WATCH_*` values in `.env`
(delete that file to go back to `.env`).

## Running from the IDE

Needs JDK 25. Put `.env` in the project root (it is picked up automatically) and run
`LuxMedReservatorApplication`, or `./mvnw spring-boot:run`.

## How it works

| Piece | Class |
|---|---|
| Login, search, dictionaries (`portalpacjenta.luxmed.pl/PatientPortal`) | `luxmed.LuxmedClient` |
| JSON → `Slot` | `luxmed.TermsParser` |
| Time of day / date / doctor / clinic filters | `watch.SlotFilter` |
| Polling with random jitter, de-duplication, stop on repeated login failures | `watch.SlotWatcher` |
| Telegram: alerts, commands, buttons (long polling, no public URL needed) | `telegram.TelegramApi`, `telegram.BotCommands`, `telegram.TelegramBot` |
| Live settings, saved to `data/watch.json` | `config.WatchState`, `config.WatchSettings` |
| Trusted-device cookies kept across restarts | `luxmed.PersistentCookieStore` |
| Booking: hold → price check → confirm, release on any problem | `watch.Booker`, `luxmed.LockTermRequest`, `luxmed.ConfirmRequest` |

API notes: [docs/luxmed-api.md](docs/luxmed-api.md). `./data` holds your LuxMed session - keep it private.
