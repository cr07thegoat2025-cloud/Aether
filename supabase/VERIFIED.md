# Schema verification — 2026-12-26

`supabase/schema.sql` was executed against the Aether project
(`sgzbbbrhoskipnvclskl`) in four ordered chunks, then verified.

## Objects created

| Object | Count |
| --- | --- |
| Tables | 6 (`aether_users`, `aether_sessions`, `aether_friendships`, `aether_requests`, `aether_messages`, `aether_calls`) |
| Functions | 18 (all `security definer`, executable by `anon`) |
| RLS | enabled on all 6 tables, **0 policies** → no direct table access |

## End-to-end smoke test (through the functions, not hand-written SQL)

| Step | Call | Result |
| --- | --- | --- |
| Create accounts | `aether_signup('zzalice'…, 'zzbob'…)` | both returned session tokens (36 chars) |
| Send request | `aether_send_request(alice → zzbob)` | `{"ok":true,"display_name":"Zz Bob"}` |
| Accept | `aether_accept(bob → zzalice)` | `{"ok":true}` |
| Friends (both sides) | `aether_friends(...)` | each sees the other |
| Search | `aether_search(alice, 'zz')` | returns `zzbob` |
| Text message | `aether_send_message(alice → zzbob, TEXT)` | stored, `on conflict do nothing` |
| Fetch | `aether_fetch(bob)` | message returned with sender + timestamp |
| Call signalling | `aether_call_push(offer)` → `aether_call_poll(bob)` | offer event returned with SDP payload |
| Logout | `aether_logout(bob)` | bob's sessions = 0, alice's session still valid |

## Security check

`aether_send_message` was called by a third account (`carol_t`) that was **not**
a friend. Postgres rejected it:

```
ERROR: P0001: You are not friends with @alice_t
```

## Cleanup

All test accounts (`zzalice`, `zzbob`, `carol_t`, earlier `alice_t`/`bob_t`) and
the scratch table were deleted. Final counts: users 0, sessions 0, friendships
0, requests 0, messages 0, call events 0 — a clean slate for real accounts.
