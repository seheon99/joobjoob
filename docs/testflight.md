# TestFlight

On a push to `main` that changes the iOS app, `.github/workflows/release-ios.yml` archives it, signs it with the distribution certificate and provisioning profile below, and uploads it to TestFlight. If any secret or variable below is missing, the upload is skipped. Submitting to the App Store is done by hand in App Store Connect.

## Secrets and variables

Set them as repository secrets and variables in GitHub. A base64 value is made with `base64 -i <file> | pbcopy`.

| Secret | Value |
| --- | --- |
| `APPLE_TEAM_ID` | The Team ID, in the membership details of the Apple Developer account |
| `APPLE_DISTRIBUTION_CERTIFICATE` | The certificate's `.p12` file, base64 |
| `APPLE_DISTRIBUTION_CERTIFICATE_PASSWORD` | The password given when exporting the `.p12` |
| `APPLE_APP_STORE_PROFILE` | The provisioning profile's `.mobileprovision` file, base64 |
| `APP_STORE_CONNECT_API_KEY` | The API key's `.p8` file, base64 |
| `APP_STORE_CONNECT_API_KEY_ID` | The Key ID shown beside the API key |
| `APP_STORE_CONNECT_API_ISSUER_ID` | The Issuer ID shown above the list of team keys |

| Variable | Value |
| --- | --- |
| `APPLE_APP_ID` | The Team ID, a dot and the bundle ID: `<Team ID>.kr.seheon.joobjoob`. The web image serves it so that sign-in links open the app |
| `API_URL` | The production API's URL |
| `GOOGLE_IOS_CLIENT_ID` | The iOS client ID for `kr.seheon.joobjoob`, in Google Cloud's credentials |

## Creating them

The certificate, App ID and profile need the Account Holder or Admin role and are in [Certificates, Identifiers & Profiles](https://developer.apple.com/account/resources).

1. **App ID:** under Identifiers, register `kr.seheon.joobjoob` as an explicit App ID and [enable](https://developer.apple.com/help/account/identifiers/enable-app-capabilities/) **Associated Domains** and **Sign in with Apple** (as a primary App ID). Do this before making the profile; a profile made earlier must be generated again.
2. **Certificate:** [make a signing request](https://developer.apple.com/help/account/certificates/create-a-certificate-signing-request/) in Keychain Access, then create an **Apple Distribution** certificate with it under Certificates. Open the downloaded certificate, and in Keychain Access's My Certificates export it with its private key as a `.p12` with a password.
3. **Profile:** under Profiles, [create](https://developer.apple.com/help/account/provisioning-profiles/create-an-app-store-provisioning-profile/) a Distribution profile of the type **App Store Connect** for that App ID and certificate, and download it.
4. **App:** in App Store Connect, add an app with that bundle ID if there is none.
5. **API key:** in App Store Connect, under Users and Access > Integrations > App Store Connect API, [generate a team key](https://developer.apple.com/documentation/appstoreconnectapi/creating-api-keys-for-app-store-connect-api) with **Developer** access, the narrowest role that can [upload builds](https://developer.apple.com/help/app-store-connect/manage-builds/upload-builds/). The `.p8` can be downloaded only once.

When the certificate or profile expires, or the app's capabilities change, make the profile again and replace the secrets.
