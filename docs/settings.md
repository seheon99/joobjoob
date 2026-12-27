# Settings

Every repository secret and variable that the workflows and Ansible read. They are set in GitHub under Settings > Secrets and variables > Actions, never in the repository.

The workflows are in `.github/workflows`:

- **Deploy**: `deploy-production.yml`, which builds the images and runs Ansible (`ansible/site.yml`).
- **Health**: `production-health.yml`, which runs `ansible/health.yml`.
- **Web check**: `release-web.yml`, which builds the web image for a pull request.
- **TestFlight**: the `testflight` job in `release-ios.yml`. It is skipped, without failing, unless every setting marked TestFlight below is set.

Ansible stops before changing the server when a setting it requires is missing or a value it receives contains a line break. `ansible/group_vars/all.yml` lists what it requires and maps the settings to the server's environment files.

## Reaching the server

| Name | Kind | Used by | Required | How to get it |
| --- | --- | --- | --- | --- |
| `ANSIBLE_PRODUCTION` | Variable | Deploy, Health | No. Unless it is `true`, both are skipped | Set it to `true` |
| `TAILSCALE_CLIENT_ID` | Variable | Deploy, Health | Yes | Client ID of a [federated identity](https://tailscale.com/docs/features/workload-identity-federation) for this repository, with the writable `auth_keys` scope and the tag `tag:ci-deploy` |
| `TAILSCALE_AUDIENCE` | Variable | Deploy, Health | Yes | Audience of the same federated identity |
| `SSH_HOST` | Secret | Deploy, Health | Yes | The server's address in the tailnet |
| `SSH_USER` | Secret | Deploy, Health | Yes | The deploy account on the server |
| `SSH_KEY` | Secret | Deploy, Health | Yes | Private key, without a passphrase, whose public key is in that account's `authorized_keys` |
| `SSH_KNOWN_HOSTS` | Secret | Deploy, Health | Yes | Output of `ssh-keyscan <SSH_HOST>`, compared with the server's own host keys. With a port other than 22, add `-p <port>` |
| `SSH_PORT` | Secret | Deploy, Health | No. Default `22` | The server's SSH port |

## Database

| Name | Kind | Used by | Required | How to get it |
| --- | --- | --- | --- | --- |
| `DATABASE_NAME` | Variable | Deploy: API, PostgreSQL | Yes | Choose it before the first deployment |
| `DATABASE_USERNAME` | Variable | Deploy: API, PostgreSQL | Yes | Choose it before the first deployment |
| `DATABASE_PASSWORD` | Secret | Deploy: API, PostgreSQL | Yes | Generate it, for example with `openssl rand -hex 32` |

PostgreSQL applies these only when it first creates the database. To change one later, change it in PostgreSQL too, or the API can no longer connect.

## Mail

| Name | Kind | Used by | Required | How to get it |
| --- | --- | --- | --- | --- |
| `SMTP_USERNAME` | Variable | Deploy: API, to send sign-in mail | Yes | The Google account that sends through `smtp.gmail.com` |
| `SMTP_PASSWORD` | Secret | Deploy: API | Yes | An [app password](https://support.google.com/accounts/answer/185833) of that account |
| `SIGN_IN_MAIL_FROM` | Variable | Deploy: API | Yes | The sender address of sign-in mail, one that account may send as |
| `STALWART_MAIL_DOMAIN` | Variable | Deploy: API, Stalwart; Health | Yes | The domain of the addresses that receive newsletters, whose MX record points at the server |
| `STALWART_PASSWORD` | Secret | Deploy: Stalwart; Health | Yes | Generate it, at least 8 characters. Deploy gives it to the management account it creates in Stalwart |
| `STALWART_REMOVAL_APPROVAL` | Variable | Deploy: Stalwart | No. When unset, a deployment that would remove webhooks from Stalwart fails | The approval digest in that failure's message, after reviewing the removal |

## Web and sign-in

| Name | Kind | Used by | Required | How to get it |
| --- | --- | --- | --- | --- |
| `API_URL` | Variable | Deploy and Web check: web; TestFlight | TestFlight: yes. Web: when unset, it calls the API on its own origin | The API's public origin, without a trailing slash |
| `GOOGLE_WEB_CLIENT_ID` | Variable | Deploy: web, API; Web check | Yes | [Google Cloud credentials](https://console.cloud.google.com/apis/credentials): an OAuth client ID of the type Web application, with `<web origin>/auth/google/callback` as an authorized redirect URI |
| `GOOGLE_CLIENT_SECRET` | Secret | Deploy: web | No. When unset, Google sign-in on the web answers 503 | The client secret of the same OAuth client |
| `GOOGLE_IOS_CLIENT_ID` | Variable | Deploy: API; TestFlight | Yes | In the same place, an OAuth client ID of the type iOS for `kr.seheon.joobjoob` |
| `APPLE_SERVICES_ID` | Variable | Deploy: web, API; Web check | Yes | [Apple identifiers](https://developer.apple.com/account/resources/identifiers/list/serviceId): a Services ID with Sign in with Apple, with the web's domain and origin as its return URL |
| `APPLE_APP_ID` | Variable | Deploy and Web check: web; TestFlight | TestFlight: yes. Web: when unset, sign-in links don't open the iOS app | The Team ID, a dot and the bundle ID: `<Team ID>.kr.seheon.joobjoob` |

## TestFlight

All are secrets that only TestFlight uses, and it requires all of them. It also requires `API_URL`, `GOOGLE_IOS_CLIENT_ID` and `APPLE_APP_ID`. Encode a file with `base64 -i <file> | pbcopy`.

| Name | How to get it |
| --- | --- |
| `APPLE_TEAM_ID` | The Team ID in the Apple Developer account's membership details |
| `APPLE_DISTRIBUTION_CERTIFICATE` | An Apple Distribution [certificate](https://developer.apple.com/account/resources/certificates/list), exported from Keychain Access with its private key as a `.p12`; base64 |
| `APPLE_DISTRIBUTION_CERTIFICATE_PASSWORD` | The password chosen for that export |
| `APPLE_APP_STORE_PROFILE` | An App Store Connect [provisioning profile](https://developer.apple.com/help/account/provisioning-profiles/create-an-app-store-provisioning-profile/) for `kr.seheon.joobjoob` and that certificate; base64. First enable Associated Domains and Sign in with Apple on the App ID |
| `APP_STORE_CONNECT_API_KEY` | A [team key](https://developer.apple.com/documentation/appstoreconnectapi/creating-api-keys-for-app-store-connect-api) with the Developer role, the narrowest that can [upload builds](https://developer.apple.com/help/app-store-connect/manage-builds/upload-builds/). Its `.p8` file can be downloaded once; base64 |
| `APP_STORE_CONNECT_API_KEY_ID` | The Key ID beside that key |
| `APP_STORE_CONNECT_API_ISSUER_ID` | The Issuer ID on the same page |

When the certificate or profile expires, or the app's capabilities change, make the profile again and replace the secrets.
