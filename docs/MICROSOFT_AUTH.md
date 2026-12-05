# Microsoft sign-in setup (required for Milestone 3+)

CraftXR signs players in with the official Microsoft → Xbox Live → Minecraft services chain
(`MicrosoftAuth`). That chain only works with an **Azure app registration that Mojang has approved
for Minecraft login**. CraftXR must use its own registration — never another launcher's client ID.

## 1. Register the app (Azure portal → Microsoft Entra ID → App registrations → New)
- Name: `CraftXR`
- Supported account types: **Personal Microsoft accounts only** (the code uses the `consumers` tenant)
- Redirect URI: none needed (device code flow)
- After creating: **Authentication → Advanced settings → Allow public client flows = Yes**
  (required for the device authorization grant)
- Copy the **Application (client) ID** (a GUID). There is no client secret — do not create one.

## 2. Request Minecraft API access from Mojang
New app IDs get HTTP 403 from `api.minecraftservices.com/authentication/login_with_xbox` until Mojang
approves them. Submit the app ID through Mojang's review form (linked from Microsoft's Minecraft
"Java Edition" API documentation; at the time of writing `https://aka.ms/mce-reviewappid`).
CraftXR shows "App not approved by Mojang" for this case.

## 3. Build with the ID
Create `android/secrets.properties` (git-ignored):
```
craftxr.msaClientId=00000000-0000-0000-0000-000000000000
```
or pass `-Pcraftxr.msaClientId=…`, or set `CRAFTXR_MSA_CLIENT_ID`. Without it the build still works
and the launcher explains that sign-in is not configured.

## What is stored
`filesDir/auth/account.bin` (internal, app-private): profile + Microsoft refresh token + Minecraft
access token, encrypted with AES-256-GCM using a non-exportable Android Keystore key
(`KeystoreCipher`). Signing out deletes it. Tokens are never logged.
