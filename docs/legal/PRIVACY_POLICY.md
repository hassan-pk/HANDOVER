# Handover Privacy Policy

> **Draft — have it reviewed by a qualified person before publishing.**
>
> Maintainer notes (remove before publishing):
>
> - Fill every placeholder in square brackets. Do not publish with placeholders left in.
> - This draft describes the app as designed for the MVP (milestones M1 to M5) plus the account
>   deletion flow the owner has approved, which is **being built**. Sections marked *(planned)*
>   describe features that do not exist yet: keep them out of the published version, or publish
>   them as "coming soon", until they ship. Check every statement against the release you publish.
> - Keep this policy, the in-app deletion screen, the deletion web page and the Play Data safety
>   form ([DATA_SAFETY.md](DATA_SAFETY.md)) consistent with each other.
> - Verify before publishing that signing out really clears the local database and files
>   (section 2.5 says it does); if not, fix the app or the wording.
> - Whether the organization or `S&H Software Solution` is the "controller" of the handover records
>   (section 3) depends on the contracts with customer organizations and the applicable law. The
>   wording below is a starting point for the reviewer.

**Effective date:** [EFFECTIVE DATE]

This policy explains what personal data the Handover app and service ("Handover", "we", "us")
collect, why, who we share it with, how long we keep it, and the choices you have. Handover is
provided by S&H Software Solution, [COMPANY ADDRESS] ("we").

Handover is a workplace tool. It records transfers of physical items between people: who gave
what to whom, when, and in what condition. Organizations (for example, your employer) use it to
keep a reliable record of who holds their equipment.

## 1. Summary

- We collect what is needed to run the service: your account details, your role in your
  organization, and the handover records you create or take part in, including photos, condition
  notes and optional signatures (drawn or typed).
- We do **not** show advertising, do **not** sell your data, do **not** use it for profiling or
  advertising, and do **not** track your location. The app contains no analytics or advertising
  SDKs.
- Handover records belong to the organization that created them. They are shared with the other
  members of that organization according to their role, and nobody outside it.
- You can delete your account at any time, in the app or by email. Your profile is anonymised;
  handover records you took part in stay with the organization, showing "Deleted user"
  (section 8).

## 2. Data we collect

### 2.1 Account data

| Data | Source | Required? |
|---|---|---|
| Name | You, or your Google account when you sign in with Google | Yes |
| Email address | You, or your Google account | Yes |
| Password | You (email sign-in only). Stored by our authentication provider as a salted hash; we never see it. | For email sign-in |
| Phone number | You | No |
| Profile picture (avatar) | You | No |
| Google account identifier | Google, when you sign in with Google | For Google sign-in |

When you sign in with Google, Google shares your name, email address and profile picture URL with
us, as shown on Google's consent screen. We do not receive your Google password or access to other
Google data.

### 2.2 Organization data

- The organizations you belong to, your **role** (owner, admin, manager or member), your
  **department**, and any **job title** or **employee code** the organization records.
- **Invitations**: the email address an invitation was sent to, who sent it and its status.
- Organization settings, departments and named locations (for example "Head office, 2nd floor").
  Locations are names typed by users, not GPS positions.

### 2.3 Asset and handover records

The core of the service:

- **Assets**: item name, category, brand, model, serial number, description, condition, status,
  location, department, a random QR code token, and photos of the item.
- **Handover records**: the item, the type of handover (issue, transfer or return), the sender and
  receiver, the location, notes, status, and timestamps (created, completed, cancelled).
- **Acknowledgements** by each party: decision (confirmed, accepted with discrepancies, or
  rejected), the condition each party recorded, notes, accessories present, reported discrepancies
  (for example damage or a missing accessory), and the time of confirmation as recorded by our
  server.
- **Photos** taken during a handover.
- **Signatures**, if you or your organization choose to use them. You can draw your signature or
  type your name instead. Both are stored as an image. A typed name is marked "Typed name" in that
  image, so it is not mistaken for a drawn signature. We do not analyse signatures or use them to
  identify you automatically.
- **Device information recorded with each confirmation**: device model, Android version and app
  version. This helps establish how and when a confirmation was made. It does not include device
  identifiers such as IMEI or advertising ID.
- **Receipts**: PDF receipts generated by our server for completed handovers, containing the
  details above, the names of the parties at the time, signatures (if any), photo thumbnails, and a
  cryptographic hash that lets anyone check the receipt has not been altered.
- **History and audit records**: a log of changes (who did what, and when) kept to make the record
  trustworthy.

**If you borrow an item without an account.** An organization can lend an item to someone outside it,
such as a contractor or client, and send them a signing link. The organization enters the
borrower's name and, if it has them, job title, email address and phone number, and may keep notes about the loan.
When you open the link and sign, we store the name you give, your signature, the condition you
record, your note and the time. Managers of that organization can see this.

**If you ask for early access on our website.** We store your name, work email address, company, what you hand over
and your team size, to contact you about Handover.

### 2.4 Photos and location

Photos are compressed on your device, and **location data (EXIF GPS tags) is removed on your device
before upload**. Handover does not request the location permission and does not record where you
are. The camera is used only when you take a photo or scan a QR code.

### 2.5 Technical data

- **Server logs**: when the app talks to our servers, our hosting provider records technical data
  such as your **IP address**, the time of the request, the request type and a user-agent string.
  These logs are used for security, abuse prevention and troubleshooting.
- **Data on your device**: the app keeps a local copy of the data you can see, plus drafts and
  queued changes, so it works on poor connections. It is stored in the app's private storage, is
  excluded from device backups, and is removed when you sign out or uninstall the app.
- **Push notification token** *(planned)*: when push notifications are added, the app will register
  a Firebase Cloud Messaging token for your device so we can notify you of handover requests. It is
  deleted when you sign out or delete your account.
- **Crash reports**: the app currently contains **no** crash-reporting SDK. Google Play may collect
  crash data under Google's own policies if you have enabled that in Android. If we add a crash
  reporter, we will update this policy first.

### 2.6 Data we do not collect

No advertising identifiers, no contacts, no location, no browsing history, no data from other
apps, no payment card details. *(When paid plans arrive, payments will be handled by Google Play;
we will receive purchase confirmations, not card details. This policy will be updated first.)*

## 3. Whose data it is: you, your organization and us

- **Your account** (section 2.1) is between you and us; we decide how it is processed.
- **Organization data and handover records** (sections 2.2 and 2.3) are created by and for the
  organization you belong to. The organization decides who it invites, what it records and how
  long it keeps its records, and it is responsible for having a valid reason to record your
  handovers (for example, managing its equipment). For those records we act on the organization's
  instructions. Questions about how your organization uses Handover should go to your organization
  first; we will help it respond.

## 4. Why we use your data, and the legal basis

| Purpose | Data | Legal basis (draft, for review) |
|---|---|---|
| Create and secure your account, sign you in | Account data, server logs | Performance of our contract with you (the terms of service) |
| Provide the service: record handovers, show history, generate receipts, send invitations and in-app notifications | Organization data, asset and handover records | Contract; the organization's legitimate interest in an accurate record of its property |
| Keep records reliable and tamper-evident (audit trail, receipt hashes, device information on confirmations) | Handover records, device information, timestamps | Legitimate interest (of the organization and of the parties) in a trustworthy record |
| Keep the service secure, prevent abuse, fix problems | Server logs, IP addresses | Legitimate interest |
| Send service emails (confirmation, password reset, invitations, receipts) | Email address, name | Contract |
| Comply with legal obligations | As required | Legal obligation |

We do not use your data for advertising, sell it, or use it to make automated decisions that
produce legal or similarly significant effects on you.

## 5. Who can see your data

- **Members of your organization**, according to their role: managers, admins and the owner can see
  the organization's assets and handovers; members see assets and handovers they are a party to.
  Your name, role and department are visible to members of the organizations you belong to.
- **Nobody outside your organization.** Data of each organization is isolated at the database
  level. QR codes contain only a random token, which reveals nothing to someone outside the
  organization.
- **Service providers (processors)** who host or operate parts of the service for us, bound by
  contracts and only acting on our instructions:
  - **Supabase** (database, authentication, file storage, server functions), with data stored in
    **Singapore**. Supabase uses cloud infrastructure providers to host it.
  - **Google** for Google sign-in, and *(planned)* Firebase Cloud Messaging for push notifications.
  - **[EMAIL PROVIDER]** for sending service emails.
- **Authorities**, when the law requires it, or to protect rights, safety and the security of the
  service.
- A **successor**, if the service is transferred as part of a merger or acquisition, under this
  policy's protections.

We do not sell or rent personal data, and we do not share it with advertisers or data brokers.

### International transfers

Your data is stored in Singapore. If a service provider processes it in another country, we
rely on appropriate safeguards such as the European Commission's standard contractual clauses or
an adequacy decision. [REVIEW: list transfers once providers and the region are final.]

## 6. Security

- All traffic between the app and our servers is encrypted (HTTPS/TLS).
- Data is encrypted at rest by our hosting provider.
- Files (photos, signatures, receipts) are kept in private storage and served only through
  short-lived links to authorised members.
- Access rules are enforced in the database itself, so a user can only reach data of their own
  organization, according to their role.
- Completed handover records cannot be edited or deleted, even by administrators; corrections are
  added as new records.

No system is perfectly secure. If a breach affects your personal data, we will notify you and the
authorities as the law requires. To report a vulnerability, contact hassan@shsoftwaresolution.com.

## 7. How long we keep data

| Data | Retention |
|---|---|
| Account data | While your account exists. On deletion it is anonymised (section 8). |
| Handover records, acknowledgements, photos, signatures, receipts, history | Kept as the organization's business records for as long as the organization keeps its Handover account, and then for [RETENTION PERIOD AFTER ORGANIZATION CLOSURE]. The organization decides when to delete them. |
| Borrowers without an account | For as long as the organization keeps the record. The organization can erase your name, contact details and signature when nothing is on loan to you; the loan and its dates stay without them. |
| Early access requests | Until you ask us to delete them, or [RETENTION PERIOD FOR EARLY ACCESS REQUESTS]. |
| Audit trail | Same as the organization's records. |
| Server logs (including IP addresses) | [LOG RETENTION PERIOD, e.g. up to 90 days], unless needed to investigate a security incident. |
| Invitations | Until accepted, revoked or expired, then kept with the organization's records. |
| Push token *(planned)* | Until you sign out, delete your account, or the token stops working. |
| Data on your device | Until you sign out or uninstall the app. |

## 8. Deleting your account

> Maintainer note: the deletion flow below is **being built** and is not in the app yet. Publish
> this section only once it ships (Play requires it before release).

You can delete your account:

- **In the app:** Profile > **Delete account**, then type `DELETE` to confirm.
- **Without the app:** email hassan@shsoftwaresolution.com from the address registered on your account, or follow
  the instructions at [ACCOUNT DELETION URL]. We may ask you to confirm the request from that
  address. We respond within [RESPONSE TIME, e.g. 30 days].

Before you can delete your account:

- you must **return any items assigned to you** (a return is recorded like any other handover);
- if you are the **only owner of an organization that has other active members**, you must transfer
  ownership to someone else first. If you are the only member, the organization is archived when
  you delete your account.

When your account is deleted:

- you can no longer sign in, and your email address and phone number are removed from our
  authentication system;
- your profile is anonymised: your name is replaced with "Deleted user", and your email address,
  phone number and profile picture are removed;
- your memberships in all organizations end;
- pending handovers you started are cancelled, and pending handovers addressed to you are
  rejected automatically;
- push notification tokens for your devices are deleted *(planned feature)*.

**What is kept:** completed handover records you took part in, including acknowledgements,
condition notes, photos, signatures and receipts, remain with the organization as its business
records and show you as "Deleted user". They are kept because the organization needs an accurate
record of who held its property and when, and may have legal record-keeping obligations
(legitimate interest and legal obligation; draft wording, for review). Receipts that were already
generated are fixed, verifiable documents and keep the name printed at the time they were issued.
Signature images are kept unchanged as well, so a name you typed or signed can still be read in
those records.
If you want your data removed from an organization's records, contact that organization; we will
help it handle your request.

## 9. Your rights

Depending on where you live (for example under the GDPR in the EU/EEA and UK, or under US state
privacy laws), you may have the right to:

- access the personal data we hold about you and get a copy;
- correct inaccurate data (you can edit your name, phone number and picture in the app);
- delete your data (section 8);
- restrict or object to some processing, including processing based on legitimate interest;
- receive your data in a portable format;
- withdraw consent where processing is based on consent;
- complain to a data protection authority.

To use these rights, contact hassan@shsoftwaresolution.com. For handover records held by an organization, we may
pass your request to that organization, which decides on its own records. We will not discriminate
against you for using your rights.

## 10. Children

Handover is a workplace tool and is not directed to children. It is not intended for anyone under
16, and we do not knowingly collect data from children under 13 (or the minimum age in your
country). If you believe a child has created an account, contact hassan@shsoftwaresolution.com and we will delete
it.

## 11. Changes to this policy

We will post any change on this page and update the effective date. If a change is significant (for
example, a new kind of data or a new purpose), we will tell you in the app or by email before it
takes effect.

## 12. Contact

S&H Software Solution
[COMPANY ADDRESS]
Email: hassan@shsoftwaresolution.com
[DATA PROTECTION OFFICER OR EU/UK REPRESENTATIVE, IF REQUIRED]
