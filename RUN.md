# How to run this

Simplest possible, from a laptop that has just been switched on.

You need **two terminal windows**. That is the one thing that trips people up: step 3
starts the app and then keeps running forever, so it never gives you your prompt back.
Everything else happens in a second window.

---

## Step 1 — Start Docker Desktop

Open **Docker Desktop** from the Start menu. Wait until it says **Running** (bottom left,
or the whale icon in the system tray stops animating).

Do not skip this or rush it. If Docker is not actually running, step 2 fails with a
confusing error about a pipe or a daemon.

## Step 2 — Start the database and the broker

Open a terminal (PowerShell). Type:

```
cd D:\chubb
docker compose up -d
```

Takes a few seconds. You should see `claims-postgres` and `claims-redpanda` started.

Check they are healthy:

```
docker compose ps
```

Both should say `Up` and `(healthy)`. If Redpanda says `starting`, wait 10 seconds and
check again.

## Step 3 — Start the application (window 1)

Same terminal is fine:

```
cd D:\chubb\backend
.\mvnw.cmd spring-boot:run
```

Wait for this line:

```
Started ClaimsPlatformApplication in 9.376 seconds
```

**Now leave this window alone.** It will keep printing log lines. That is correct — it
means the app is running. Closing it or pressing Ctrl-C stops the app.

> **If this fails** with `Rename-Item ... Access to the path ... is denied` and
> `Cannot start maven from wrapper`, just run the same command again. The first attempt
> downloads Maven and can lose a race with a virus scanner; the second attempt finds the
> download and works.

The API is now at `http://localhost:8080`.

## Step 4 — Open a second terminal (window 2)

In the Claude Code app, click the **`+`** in the Terminal panel. In Windows Terminal,
press **Ctrl+Shift+T**.

This is the window you type everything else into.

## Step 5 — Run the demo (window 2)

```
& 'C:\Program Files\Git\bin\bash.exe' -c "cd /d/chubb && ./scripts/smoke-test.sh"
```

This walks one claim from report to settlement, checks that the refusals refuse, checks
that a retried submission returns the original claim, and waits for the manager dashboard
to catch up through Kafka. It ends with:

```
Smoke test passed.
```

Safe to run as many times as you like — it creates a fresh claimant each run.

> The full path to `bash.exe` is deliberate. The `bash` on PATH is WSL's, which sees the
> disk as `/mnt/d` instead of `/d`, so the short version fails confusingly.

## Step 6 — Look at the dashboard directly (window 2)

```
curl.exe -s -H "X-User-Id: manager-1" -H "X-User-Role: MANAGER" http://localhost:8080/api/manager/dashboard
```

Open claims, how many are unassigned, outstanding liability per market, the pipeline by
status, and workload per officer. None of it reads the claim tables — it is all built from
events that travelled through Kafka.

---

## The tests

These are the exception: they need **nothing** running. No app, no Docker. The domain
layer has no infrastructure dependencies, which is the whole point of it.

```
cd D:\chubb\backend
.\mvnw.cmd test
```

Expect `Tests run: 40, Failures: 0, Errors: 0`.

---

## Shutting down

1. In window 1, press **Ctrl+C** to stop the app.
2. Then:

```
cd D:\chubb
docker compose down
```

Data survives in a Docker volume, so the next startup still has your claims. To wipe it
and start clean, use `docker compose down -v` instead.

---

## If something is wrong

| Symptom | Cause | Fix |
|---|---|---|
| `Web server failed to start. Port 8080 was already in use` | the app is already running in another window | use the one that is running, or Ctrl+C it first |
| `Cannot start maven from wrapper` | first-run download race | run the same command again |
| `Connection refused` from the smoke test | the app is not up yet | wait for `Started ClaimsPlatformApplication` in window 1 |
| Dashboard figures do not change | the broker is down | `docker compose ps` — Redpanda should be `healthy` |
| Dashboard numbers lag by a second | this is correct | reads are eventually consistent by design; the response carries `asOf` |

The app deliberately **starts without the broker.** Claims can be reported and assessed
with Kafka down; the events wait in the outbox and publish when it comes back. So a broken
Redpanda stops the dashboard updating, not the API working.
