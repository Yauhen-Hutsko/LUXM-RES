# LuxMed Patient Portal API (unofficial)

Mapped from a browser capture of the web UI (December 2026). Base URL:
`https://portalpacjenta.luxmed.pl/PatientPortal`. Everything can change without notice.

## Session

| Step | Call | Notes |
|---|---|---|
| Login | `POST /Account/LogIn` `{login, password}` | → `{succeded, token, errorMessage, ...}`; session lives in cookies |
| Device check | `GET /NewPortal/mfa/GetAnonymousDeviceStatus` | `deviceStatus: 2` = untrusted device, code required |
| Request code | `POST /NewPortal/mfa/AddTrustedDevice` `{tokenType: 2, deviceName}` | `tokenType 2` = e-mail; → `{sessionId, timeout: 300, maxAttemptCount: 3}` |
| Confirm code | `POST /NewPortal/mfa/ConfirmTrustedDevice` `{sessionId, code}` | → `{errorCode: null}` on success |
| Anti-forgery | `GET /NewPortal/security/getforgerytoken` | → `{token}`; send as `xsrf-token` header afterwards |

Headers the UI sends: `X-Requested-With: XMLHttpRequest`, `Origin`, `Referer`, `xsrf-token`.
The search also sends an opaque `pact` header (looks like a client fingerprint); not sent by this app so far.

## Dictionaries

- `GET /NewPortal/Dictionary/cities` (Kraków = `3`)
- `GET /NewPortal/Dictionary/serviceVariantsGroups`
- `GET /NewPortal/Dictionary/facilitiesAndDoctors?cityId=&serviceVariantId=`
- `GET /NewPortal/Reservation/GetLimits` → `{canReserve, maxReservedVisitsCount, reservationsCount}`

## Search

`GET /NewPortal/terms/index?searchPlace.id=3&searchPlace.type=0&serviceVariantId=&languageId=10&searchDateFrom=&searchDateTo=&searchDatePreset=&facilitiesIds=&doctorsIds=&processId=<uuid>&delocalized=false`

`facilitiesIds` takes **clinic group** ids (an address, e.g. `353` = ul. Lublańska 34).
Response: `termsForService.termsForDays[].terms[]` with `dateTimeFrom/To`, `doctor`, `clinicId`, `clinicGroupId`,
`roomId`, `scheduleId`, `serviceId`, `isTelemedicine`, `partOfDay`.

## Booking

1. `POST /NewPortal/Reservation/LockTerm` — holds the slot. Body is built from the term (see `LockTermRequest`).
   Response `value.temporaryReservationId`, `value.valuations[].price` (**0 = covered by package; >0 = you pay**),
   `value.conflictedVisit`, `errors`.
2. `POST /NewPortal/Reservation/Confirm` — books it. Body: `serviceVariantId, executedTriageId (null unless the
   symptom questionnaire ran), doctorId, facilityId, roomId, temporaryReservationId, referralId, eReferralId, date,
   timeFrom, parentReservationId, referralRequired, valuationId, scheduleId, valuation` (the first valuation object from
   LockTerm, sent back as-is). Response `value.reservationId`, `errors`, `hasErrors`.
3. `POST /NewPortal/Reservation/ReleaseTerm?reservationId=<temporaryReservationId>` `{}` — gives the slot back.
