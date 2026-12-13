---
status: accepted
---

# Email sign-in uses a one-time sign-in link, not a password

Besides Google and Apple, users can sign in with a sign-in link: they enter their own email address, and joobjoob mails a link that works once and expires after 15 minutes. The same mail carries a 6-digit code, so someone who reads it on another device can type the code instead. We added this because a newsletter needs an Account User, and privacy-minded users who won't link Google or Apple otherwise had no way to get newsletters. A link needs no stored password, no reset flow and no password rules.

An email identity is just another row in `user_identities` alongside Google and Apple. Accounts are never merged by matching email addresses: the same address on a Google account and on a sign-in link makes two separate accounts, until the user links them from 내 정보 while signed in. Addresses at our own domains are refused, because a sign-in link sent to a personal address would land in the user's own feed. The refused domains come from an environment variable, and each entry covers the domain and all of its subdomains (today `seheon.kr`).

## Considered Options

- **Google and Apple only:** rejected because users who refuse social login could never receive newsletters. Guest mode only covers RSS.
- **Email and password:** rejected because storing passwords and running resets costs more than mailing a link.
- **Merging accounts that share an email address:** rejected because whoever controls the inbox would take over the social account, and Apple's relay addresses don't match anyway.

## Consequences

- joobjoob has to send mail for the first time. Until now Stalwart only received it.
- Changing the sign-in email means linking a new address and unlinking the old one. There is no change action.
