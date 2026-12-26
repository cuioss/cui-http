# WS-02: Client hardening for 3.4

epic: cui-http-3-4-gateway-contract

> Charter document for one workstream. Tracked in the `workstreams[]` field of the epic header.

## Charter

The two gaps of `de.cuioss.http.client` that the Token-Sheriff quality review of 2026-12 traced to this
library: a blocking call has no deadline for the whole exchange, and the adapter logs the text of a failed
exchange as it arrived. Closed when PLAN-03 has landed and cui-http 3.4 is released to Maven Central.

## Scope

- In scope: the client adapter and handler packages, the client log messages, their tests, the client
  documentation and the upgrade notes.
- Out of scope: the security pipelines and the forwarded package (WS-01), and every change in Token-Sheriff
  (its own loader, back channel and log calls stay with the Token-Sheriff findings VS-1, VS-10, VS-33, CL-2).

## Plans

| Plan | Status | Notes |
|------|--------|-------|
| PLAN-03-client-deadline-and-log-sanitising | staged | Deadline for one exchange, sanitised failure text in HTTP-114, HTTP-200 and the failure result |
| PLAN-05-client-closeout | staged | Closeout of the minors of PLAN-03 and PLAN-04: cancellation edge cases, failure text, tests and notes |

## Sequencing and Surface Notes

- Shares only the two appended documents (`doc/upgrade-notes.adoc`, `doc/LogMessages.adoc`) with PLAN-01 and
  PLAN-02, so it can run beside either.
