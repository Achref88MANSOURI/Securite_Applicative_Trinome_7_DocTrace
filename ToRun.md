1. downloaded maven

2. Run:

	a. `C:\Users\amin\Documents\Tools\apache-maven-3.10.2\bin\mvn.cmd dependency:go-offline`

4. Packaging - Run:
   a. `$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-25.0.5.10002-hotspot'`

   b. `& 'C:\Users\amin\Documents\Tools\wildfly-42.0.0.Final\bin\jboss-cli.bat' --connect --command="deploy C:\Users\amin\Documents\Projects\Securite_Applicative_Trinome_7_DocTrace\doctrace-api\target\doctrace-api-0.1.0-SNAPSHOT.war"`
5. Run:

   a.`$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-25.0.5.10002-hotspot'`

   b.`& 'C:\Users\amin\Documents\Tools\wildfly-42.0.0.Final\bin\standalone.bat' -b 127.0.0.1`
6. Check `127.0.0.1:8080/api/health`

OR

### 8.2 Startup and API Deployment

```powershell
# Terminal 1: start the server (keep this terminal open)
& "C:\Tools\wildfly-42.0.0.Final\bin\standalone.bat" -b 127.0.0.1

# Terminal 2: from the repository root, with the WAR previously built
& "C:\Tools\wildfly-42.0.0.Final\bin\jboss-cli.bat" --connect `
  --command="deploy doctrace-api\target\doctrace-api-0.1.0-SNAPSHOT.war"
```

WildFly reported a successful startup:


### 8.3 Undertow Static Handler

The default server initially used `welcome-content`, pointing to `${jboss.home.dir}/welcome-content`. This handler **was not modified directly**; a new handler was created:

```powershell
& "C:\Tools\wildfly-42.0.0.Final\bin\jboss-cli.bat" --connect `
  --command="/subsystem=undertow/configuration=handler/file=doctrace-frontend:add(path=C:/Tools/doctrace-deploy/frontend,directory-listing=false,follow-symlink=false)"
```

Reading the configuration confirmed:

```text
"path" => "C:/Tools/doctrace-deploy/frontend"
"directory-listing" => false
"follow-symlink" => false
```

The `/` path of the default Undertow host was then mapped to the new handler:

```powershell
& "C:\Tools\wildfly-42.0.0.Final\bin\jboss-cli.bat" --connect `
  --command="/subsystem=undertow/server=default-server/host=default-host/location=\/:write-attribute(name=handler,value=doctrace-frontend)"
```

WildFly requested a reload (`reload-required`). This was executed:

```powershell
& "C:\Tools\wildfly-42.0.0.Final\bin\jboss-cli.bat" --connect --command=":reload"
```

Both URLs were verified again after this reload.


can't verify/build:

RUN:

```xml

$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-25.0.5.10002-hotspot'
$env:Path = "$env:JAVA_HOME\bin;$env:Path" 

```

## 9. Frontend and secure demo setup

Build the SPA, then point the existing Undertow static file handler at `frontend\dist` (or use the `FRONTEND` path rendered by the CI WildFly profile). Serve the SPA and `/api` from the same HTTPS WildFly origin:

- `/` and `/login` serve the React application.
- The sign-in button navigates to `/api/auth/login`; WildFly performs OIDC with Keycloak through `/auth`.
- After authentication, the dashboard calls `/api/auth/me` and `/api/documents`.
- Publishers can publish PDFs, manage explicit document grants, and download marked copies when a grant is active. Auditors can submit PDFs for verification.

Set `OIDC_PROVIDER_URL` in the WildFly process to the realm URL exposed through the same public origin, for example `https://localhost:8443/auth/realms/doctrace`. Configure the Keycloak client `doctrace-web` as a public client with Standard Flow, PKCE S256, the HTTPS redirect URI `<origin>/api/*`, and the DocTrace realm roles. Do not enable the password/direct-grant flow.

The demo requires server-managed account mappings. Set the WildFly JVM property `-Ddoctrace.accounts.file=<absolute path>` to a UTF-8 file in this format:

```text
# OIDC subject|ROLE[,ROLE...]|clearance (1-9)|active
<publisher-subject>|PUBLISHER|5|true
<reader-subject>|READER|3|true
<auditor-subject>|AUDITOR|3|true
```

Use the OIDC `sub` value shown as the signed-in subject on the dashboard. Each mapping must agree with the roles configured for that user in Keycloak. Grant recipients must already have an active server mapping with `READER` or `PUBLISHER` and sufficient clearance. Browser input cannot assign roles or clearance.

Also configure `doctrace.keystore.path` and `doctrace.keystore.passwordFile`; without the keys, publishing, download, and verification return service unavailable. The current scanner implementation is unavailable by default. For a local-only demo, `-Ddoctrace.dev.allowUnscannedUploads=true` enables publishing without antivirus scanning and emits a warning; never enable this for production.

Account mappings come from the server file, but documents, grants, audit events, and distribution records are currently in-memory and are lost when WildFly restarts. This is a demo integration, not persistent production storage. The existing access policy still requires a publisher to explicitly grant access before anyone (including the owner) can download a marked copy.
