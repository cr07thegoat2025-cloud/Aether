# Aether cloud — already set up for you ✅

**You do not need to do anything.** Aether v1.2.1 ships pre-connected to its
Supabase project (URL + public anon key are compiled in), and the database
schema is already installed and verified:

| Check | Result |
| --- | --- |
| Tables | `aether_users`, `aether_sessions`, `aether_friendships`, `aether_requests`, `aether_messages`, `aether_calls` |
| Security | RLS enabled on all six, **zero** policies — the public key cannot read them directly |
| Verified end to end | signup → login → search → send/accept request → friends on both sides → text + voice message → call offer/poll |
| Verified blocked | a non-friend trying to message is rejected by Postgres (`You are not friends with @alice`) |

Install the APK, sign up, and your friend on the other phone (same APK) can find
you by username. Nothing to paste, nothing to run.

---

## Optional: run your own project

If you ever want your own backend, the steps below are all that is needed.

## 1. Create the project

1. Go to **https://supabase.com** → *Start your project* → sign in with GitHub/Google.
2. *New project* → name `aether`, choose a database password (you will not need
   it in the app), pick the region closest to you, create.
3. Wait ~2 minutes for provisioning.

## 2. Create the tables and functions

1. In the project, open **SQL Editor → New query**.
2. Copy the whole of [`supabase/schema.sql`](supabase/schema.sql) from this repo.
3. Paste, press **Run**. You should see *Success. No rows returned*.

This creates the tables, locks them down, and adds the server functions the app
calls (`aether_signup`, `aether_login`, `aether_send_request`, …).

## 3. Copy two values

**Project Settings → API**:

| Value | Looks like |
| --- | --- |
| **Project URL** | `https://abcdefghijkl.supabase.co` |
| **anon public** key | `eyJhbGciOiJIUzI1NiIsInR5cCI6...` (long) |

> The anon key is designed to be public — it only allows calling the functions
> above, and every function checks your session token. Never copy the
> `service_role` key into the app.

## 4. Paste them into Aether

On the sign-in screen tap **“Connect a server →”**, paste the URL and the anon
key, press **Save**. The label under the card changes to
*“Connected to yourproject.supabase.co”*. That is it — no rebuild needed.

Then **Sign up** with a username and password. Your friend installs the same
APK, connects to the **same** project URL + key, and signs up on their phone.

## 5. Add each other

1. Friends tab → **＋** → type your friend's username → **Search**.
2. Tap the result → the request is sent to their phone.
3. They open the app: the Friends tab shows **Friends (1)**, tap **Accept**.
4. You both get a chat. Text, voice notes, documents and calls now cross devices.

---

## How it works (short version)

* Passwords are hashed with bcrypt **inside Postgres**; the app never stores them.
* Sign-in returns a random session token; every call is authenticated by it.
* Tables have Row Level Security enabled with **no** policies, so the anon key
  cannot read or write them directly — only through the `aether_*` functions,
  which validate the token first.
* Chats are only allowed between accounts that accepted each other.
* Attachments are base64 in a message row, capped at 2 MB per file.
* Messages are pulled by polling every few seconds while the app is in front
  (no push service required, so nothing to configure).

## Troubleshooting

| Message in app | Meaning |
| --- | --- |
| *Server rejected the API key* | Wrong/partial anon key in server settings |
| *Server function missing — run supabase/schema.sql* | Step 2 was skipped or used another project |
| *No account called @x* | That username has not signed up on this project yet |
| *Could not reach the server* | URL wrong, or the device is offline |
