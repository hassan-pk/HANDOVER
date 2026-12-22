# Android: handover flows (M4)

How the app implements [docs/api/handovers.md](../api/handovers.md), the Activity feed of
[docs/api/reports.md](../api/reports.md) (`my_activity`) and receipt downloads of
[docs/api/receipts.md](../api/receipts.md), offline-first like assets
([assets-and-sync.md](assets-and-sync.md)).

| Module | Contents |
|---|---|
| `:core:model` | `Handover`, `HandoverDetails`, drafts, `HandoverPolicy` (type and gating, proposal §1.5), `ResponseRules` (answer rules), `HandoverStoragePaths`, `HandoverLinks` (`handover://h/<id>`). |
| `:core:database` | Room v4: `handovers`, `handover_accessories`, `handover_acknowledgements`, `handover_photos`, `handover_discrepancies`, `asset_assignments`, `notifications`, `handover_drafts`, `remote_snapshots`; member role, department and job title on `org_members`; `TransactionRunner`. |
| `:core:network` | `HandoverRemoteDataSource`: table reads, the handover RPCs, `mark_notifications_read`, `dashboard_summary`, `my_activity`, evidence uploads, signed URLs. |
| `:core:data` | `HandoverRepository`, `ActivityRepository`, `HandoverOutboxHandler` (behind `RoutingOutboxHandler`), `HandoverPullSyncer` (called by `PullSyncer`), `HandoverFileStore`. |
| `:feature:handover` | Create wizard, receiver inspection and answer, handover details, success screen, Handovers tab, Home dashboard, Activity tab. |
| `:feature:assets` | “Hand over” and “Return” on asset details. |

## Local identity

- A handover's local key is its `client_id`. For a handover created on this device it is the draft
  id, generated when the wizard opens; it is also the evidence folder name
  (`<org>/<client_id>/…` on the server, `files/handover-evidence/<client_id>/` on the device).
  `handovers.id` (server id) is null until the server records it. Routes accept either key, so
  links and notifications (server ids) open the same screen.
- Children are keyed to the handover's client id. Acknowledgements keep their `client_id`
  (the sender's and the receiver's idempotency keys), photos their storage path.
- `sync_state` is `Pending` while a submission, answer or cancellation is queued (“Not sent
  yet”), `Failed` (“Refused”, or “Could not
  be sent” without a refusal) with the server's rule code when it was refused, and
  `Recorded` only once the server's answer replaced the local rows.

## Commands and the outbox

Each command writes its optimistic rows and its outbox entries in one Room transaction:

| Command | Entries (each `depends_on` the previous one) |
|---|---|
| Submit | `UploadFile` signature → `UploadFile` photo… → `SubmitHandover` (entry id = handover client id) |
| Respond | `UploadFile` signature → `UploadFile` photo… → `RespondToHandover` (entry id = receiver ack client id) |
| Cancel | `CancelHandover`, after any entry still queued for the handover |
| Mark read | `MarkNotificationsRead` (the notifications are read locally at once) |

- Uploads use `upsert = false` on deterministic paths; “already exists” is success. A missing file
  fails with `FILE_MISSING`. The sender's signature is `sender.png`; each answer has its own,
  `receiver-<answer id>.png`, because an uploaded file is never replaced and an answer can be made again.
- Both client ids are generated once per draft and reused for every retry, so a replay after a lost
  response returns the existing handover. Network errors retry with backoff; rule codes mark the
  handover `Failed`.
- A refused submission offers **Edit and resubmit** (a new draft with new client ids, the refused
  copy removed) or **Discard**. A refused answer or cancellation offers **Retry** or **Remove**
  (back to the server's version). The server's version is read first, and nothing is dropped when that fails. A
  submission with an unknown outcome is looked up before it is discarded, cancelled or resubmitted. A
  cancellation is not held back by a refusal. A submission that failed without a refusal offers **Retry** first: it is
  sent again as it is, with the same client id. **Edit and resubmit** is the second choice, in case its content is the cause.
- Upload entries for handovers carry a `bucket` and are routed to the handover handler; asset photo
  uploads keep going to `AssetOutboxHandler`.

## Pull

After the asset tables, `HandoverPullSyncer` reads:

1. `handovers` by `updated_at` (keyset pages), then the children of each stored page. Rows with a
   queued local command are not overwritten.
2. Discrepancy resolutions (`created_at` or `resolved_at` after the cursor).
3. `asset_assignments` started or ended after the cursor (skipped quietly when not visible).
4. `notifications` by `created_at`. A notification read on this device stays read.

`dashboard_summary` and `my_activity` are online reads; their last answer is kept in
`remote_snapshots` and shown with its time while offline.

## Screens

- **Create wizard**: Asset → Receiver → Inspection → Review. Opened from an asset (details, scan or
  “Return” on Home) it starts at Receiver. The type is chosen by `HandoverPolicy` from the asset's
  holder, the user's role and `allow_peer_transfers`; return receivers are Manager+. Condition and
  accessories are prefilled from the last handover. The draft is saved to Room on every change and
  restored after process death; the signature pad survives through its saver. A draft left unfinished is
  offered again when the wizard opens (“Go on” or discard).
- **Signature**: drawn, or the full name typed instead. Both are sent as the same kind of picture, and a typed one carries
  the words “Typed name”; the data does not tell them apart, so texts only say “Signature of X”.
  It counts only for what was signed: when anything the person confirms changes, the signature is removed and the
  page says so (`rememberSignaturePadState(content)`).
- **Receiver**: Inspect (condition, accessory verification, discrepancies, photos, notes) → Decide
  (Accept, Accept with problems, Reject) following `ResponseRules`. The app says “problem” for what the
  data calls a discrepancy. Missing accessories are reported as `missing_accessory` automatically, and so is a condition
  worse than the sender's. Accepting is a slide, two taps, or a plain button ([motion.md](motion.md)).
- **After sending or answering**: “Handover sent” and “on record” appear only once the server has confirmed;
  until then the page says that it is saved on this phone.
- **Details**: record banner, time strip (started, confirmed, ended), timeline, parties, both inspections side by side, accessories,
  discrepancies, photos and signatures (downloaded through signed URLs and kept), receipt card
  (open in a PDF viewer or share through the app's FileProvider; “being generated” until
  `receipt_path` is set), Cancel for the initiator or Manager+,
  also before it is sent: it is then deleted from the phone, or cancelled on the server later if it may have arrived.
- **Handovers**: Needs my action / In progress / Completed, a search over asset, tag, serial number, person and receipt
  number that narrows all three, and on each row the deadline, receipt number and open problems. A chip on
  Completed shows only those with open problems. Until the first sync the tab shows that it is loading, or that nothing
  could be loaded, never that there is nothing. An unsent or
  refused record says so and never “Waiting for response”.
- **Home**: the first handover waiting for you, unsent and refused work with a way to it, the assets with you.
  It counts what the device knows once it has synced, and says when nothing could be loaded. A manager of an
  organization without assets is offered “Add your first asset”.
- **Activity** (behind the bell on Home): my feed and notifications; opening one marks it read and opens its
  handover.
