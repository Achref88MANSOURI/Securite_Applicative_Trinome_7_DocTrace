# Validation du kit livré

Date : 5 décembre 2026. Les tests suivants ont été exécutés dans le conteneur de préparation du ZIP, et non sur AWS.

| Vérification | Résultat |
|---|---|
| Analyse YAML avec PyYAML BaseLoader (3 workflows), présence des jobs et résolution des dépendances `needs` et workflow local | PASS |
| Syntaxe Bash (`bash -n`) pour 4 scripts | PASS |
| Syntaxe Python (`ast.parse`) pour 4 scripts | PASS |
| Lecture JSON du descripteur OIDC | PASS |
| Génération CLI et realm à partir de données fictives : substitutions, rôles READER et utilisateur sans rôle | PASS |
| Packaging sur fixtures : WAR inchangé, contenu de l'archive frontend, SHA-256, manifeste | PASS |
| Gate SAST : 6,9 autorisé, 7,0 et 9,8 bloqués, rapport manquant bloqué | PASS |
| Vérification de l'intégrité ZIP | PASS (voir livraison) |

## Non exécuté ici

L'environnement de préparation ne dispose pas de Java 25 (Java 21 seulement), de Maven, de Docker, d'actionlint ni de ShellCheck. Aucun build Maven ou npm du projet, aucun lancement de WildFly ou Keycloak, aucune analyse Gitleaks/CodeQL/Trivy ni aucun test navigateur réel n'a été exécuté. Les assertions sont des tests à exécuter dans GitHub Actions; le résultat réel peut révéler des incompatibilités. Les images OCI doivent être résolues sur le runner; aucune valeur n'a été inventée. La configuration CLI n'a pas été validée par le parseur WildFly en local. La validation YAML ne garantit pas à elle seule la validité du workflow GitHub Actions.

## Critères du premier run

- Tous les jobs CI s'exécutent sur un runner GitHub hébergé, sans connexion à AWS.
- Les 2 artefacts sont produits et réutilisés; les contrôles de sécurité bloquent si nécessaire.
- La configuration WildFly vierge s'applique correctement; l'API, la PWA et Keycloak sont servis par Undertow.
- Les tests HTTP/TLS, OIDC, RBAC et CSRF réussissent. Si un test échoue, corriger le code/configuration et relancer, plutôt que désactiver le contrôle.
- Le job release publie exactement 4 fichiers uniquement après succès de tous les jobs. Vérifier les SHA256SUMS.
- Les permissions CodeQL et Gitleaks, les éventuels conflits avec des workflows déjà présents et les restrictions du dépôt sont à confirmer.

Le kit est un candidat d'intégration à tester sur une PR, pas une garantie que le pipeline est déjà opérationnel de bout en bout.

## Vérification de l'intégration locale — 6 décembre 2026

Les résultats ci-dessus décrivent la préparation du kit. Les contrôles ci-dessous ont été réellement effectués sur le dépôt intégré, sous Windows, sans connexion à AWS.

### Fichiers et adaptations

- Modifiés : `.github/workflows/ci.yml`, `.github/workflows/wildfly-upgrade.yml`, `doctrace-api/src/main/webapp/WEB-INF/oidc.json`.
- Ajoutés : `.github/workflows/wildfly-integration.yml`, les deux documents CI, `ci/config/keycloak-version.txt`, `ci/deployment/wildfly.cli.in` et les huit scripts de `ci/` (`browser-tests.py`, `download-wildfly.py`, `package-release.sh`, `render-config.py`, `run-integration.sh`, `sarif-gate.py`, `scan-dependencies.sh`, `smoke-tests.sh`).
- OIDC : seule la valeur `provider-url` est remplacée par `${env.OIDC_PROVIDER_URL}`, sans valeur de production par défaut. Le client public, PKCE, les exigences TLS et tous les autres paramètres existants sont préservés.
- Tests navigateur : remplacement de `X-CSRF-Token` par `X-DocTrace-CSRF`, conformément à `CsrfProtectionFilter.CSRF_HEADER`. Aucun changement du filtre ou de la logique de sécurité.
- Workflows : conservation des pushes sur toutes les branches, déjà présents dans le dépôt. Le kit limitait ces pushes à `main`, ce qui aurait supprimé les contrôles sur la branche de travail.
- Documentation : adaptation des consignes d'installation à l'intégration effectuée, sans changement de branche, commit, push, CD ou intervention sur la VM.

### Résultats locaux

| Vérification réellement exécutée | Résultat |
|---|---|
| `mvn -B -ntp clean verify`, Java 25.0.5.1 / Maven 3.10.2, cache temporaire explicite | PASS : 26 tests, aucune erreur ni échec, WAR généré |
| `npm ci --offline`, Node 26.13.0 / npm 11.20.0 | PASS : dépendances du lockfile installées depuis le cache local |
| `npm run lint` et `npm run build` | PASS : manifeste DocTrace, `index.html` et `sw.js` générés |
| Analyse des trois YAML avec Jackson YAML installé avec WildFly; dépendances `needs`, chemins de scripts et paramètres des appels au workflow réutilisable | PASS |
| `bash -n` sur les quatre scripts shell, `ast.parse` sur les quatre scripts Python, lecture JSON OIDC | PASS |
| Chargement du descripteur réel par `OidcClientConfigurationBuilder` de WildFly 42 | PASS : variable résolue vers `https://localhost:8443/auth/realms/doctrace`, PKCE actif |
| Application du batch CLI avec WildFly 42 embarqué en mode administration, configuration copiée dans un dossier temporaire | PASS : batch accepté; chemins de test Windows substitués, configuration locale active inchangée |
| Packaging avec le WAR et le frontend réellement construits | PASS : quatre fichiers, WAR identique, contenu PWA, empreintes et manifeste vérifiés |
| Gate SARIF sur fixtures : 6,9 accepté; 7,0 / 9,8 / erreur sans score refusés; rapport ou analyse absents refusés; analyse sans résultat acceptée | PASS |
| Comparaison des scripts du professeur et des paramètres OIDC avec `HEAD`; inventaire des 16 fichiers du kit | PASS : originaux préservés, chaque fichier utile présent à destination |
| `git diff --check`, branche et stashes | PASS : aucun défaut d'espacement; branche inchangée, deux stashes conservés |

Le premier essai Maven utilisait un répertoire de cache inaccessible (`C:\.m2`); le mode hors ligne n'avait pas le plugin clean nécessaire. La vérification finale a réussi après copie du cache utilisateur dans un dossier temporaire et téléchargement des dépendances manquantes. Aucun POM n'a été modifié. Pour le packaging local sous Git Bash Windows, `sha256sum --text` a été utilisé via une fonction temporaire pour reproduire la sortie Linux (sans marqueur binaire `*`); le script livré n'a pas été modifié.

### Limites et suite

Docker, actionlint et ShellCheck ne sont pas disponibles dans cette session. Le scénario complet WildFly + conteneur Keycloak + Chromium, les scans Gitleaks/CodeQL/Trivy, le téléchargement WildFly et le rendu Linux de `render-config.py` restent à exécuter sur le runner GitHub hébergé. La validation CLI en mode administration ne démontre pas le démarrage des services TLS, des filtres Undertow ni le parcours OIDC réel. Aucun workflow distant n'a été lancé.

Le dossier temporaire annoncé n'était pas présent dans le dépôt : la source a été retrouvée dans `Downloads/DocTrace_CI_DevSecOps`. Ses 16 fichiers sont intégrés à la racine selon leur arborescence; cette copie extérieure au dépôt et son ZIP ont été laissés en place. Aucun dossier temporaire du kit ne subsiste dans le dépôt.

Avant tout futur usage du WAR sur un autre environnement, son processus WildFly devra fournir `OIDC_PROVIDER_URL`. Cette intégration ne modifie pas la configuration de production et ne déploie aucun artefact.

## Corrections du premier run CI — 6 décembre 2026

Référence : [run 47581299700](https://github.com/Achref88MANSOURI/Securite_Applicative_Trinome_7_DocTrace/actions/runs/47581299700), commit `b71dcbf4921cf98395d35cf5e339182d4a93ec12`. Les logs des jobs SCA et Integration ont été lus via le connecteur GitHub. L'échec Release est la conséquence attendue des deux échecs amont; son mécanisme reste inchangé.

### Dépendance cross-spawn

Cause confirmée : le lockfile et les deux chemins ESLint / foreground-child résolvaient `cross-spawn@7.0.6`, signalé par Trivy pour CVE-2026-137198 et CVE-2026-137199. Le registre npm a été interrogé : `7.1.0` et `6.0.7` existent, ainsi que `7.1.2`. `npm update cross-spawn --package-lock-only --ignore-scripts --no-audit --no-fund` a résolu normalement `7.1.2` dans la plage `^7.0.6`. Seuls la version, l'URL et le hash d'intégrité de cette entrée du lockfile changent. Aucun override ni changement de `package.json`.

`npm ci`, `npm ls cross-spawn --all`, `npm run lint` et `npm run build` réussissent. La vérification du lockfile et des paquets installés ne trouve que `cross-spawn@7.1.2`. Trivy 0.76.0 réel détecte 489 paquets npm, dont cette version, et aucune vulnérabilité HIGH/CRITICAL avec la base téléchargée pendant la vérification. `npm audit` retourne encore quatre alertes modérées concernant glob, minimatch et leur propagation à workbox-build / vite-plugin-pwa; elles restent hors de cette mise à jour ciblée. Aucun `npm audit fix` n'a été utilisé.

### Arrêt de l'intégration et diagnostics

Le log d'origine ne contient que `Certificate was added to keystore`, puis le code 1. Il ne prouve ni la réussite de l'enregistrement Java ni un échec de NSS. La commande `keytool ... >/dev/null` masquait sa sortie standard, où les erreurs peuvent être écrites. Une reproduction locale avec un truststore en lecture seule produit précisément le message d'ajout sur stderr, une `java.io.FileNotFoundException` sur stdout et le code 1. Après rétablissement de l'écriture, l'import et la lecture de l'alias réussissent. **Le truststore en lecture seule est une hypothèse reproduite, pas une cause confirmée du runner d'origine**, dont la sortie manquante n'est pas récupérable.

La copie privée de `cacerts` est désormais rendue inscriptible, et son état initial est indiqué par `writable=yes/no`. Import et vérification de l'alias Java ont des étapes distinctes. NSS utilise explicitement `/usr/bin/certutil` de libnss3-tools, une base SQL neuve dans un HOME temporaire, une initialisation non interactive, un import PEM explicite et une lecture de contrôle. Le navigateur reçoit ce HOME et conserve le cache Playwright initial via `PLAYWRIGHT_BROWSERS_PATH`. Aucune défaillance NSS précise n'a été établie par les anciens logs.

Les gestionnaires ERR/EXIT enregistrent étape, ligne et code de sortie dans `diagnostics.txt`, ajouté à l'upload `if: always()`. Les journaux de commande sont privés; seuls des codes/classes d'erreur autorisés et des messages fixes sont extraits. Les logs bruts, clés, mots de passe et réponses contenant potentiellement des jetons ne sont pas publiés. Des fixtures vérifient la conservation du diagnostic avant les smoke tests, la propagation d'un code 42 et l'absence de mots de passe, clés et jetons fictifs dans les sorties. Aucun `set -x`, `curl -k` ou contournement de validation TLS n'est ajouté.

### Couverture Java et npm de Trivy

Cause confirmée dans [le code Trivy 0.76.0](https://github.com/aquasecurity/trivy/blob/v0.76.0/pkg/commands/artifact/run.go#L209) : `fs` désactive les analyseurs de paquets individuels, dont [JAR/WAR](https://github.com/aquasecurity/trivy/blob/v0.76.0/pkg/fanal/analyzer/const.go#L249). La présence d'un WAR dans `/scan` ne suffisait donc pas. `rootfs` conserve l'analyse des archives et désactive les lockfiles, ce qui justifie deux commandes distinctes dans le même job : `rootfs --pkg-types library /scan/backend` et `fs --include-dev-deps /scan/frontend`.

Le WAR exact du run a été téléchargé et son ZIP vérifié avec le SHA-256 fourni par GitHub. Il contient les deux JAR `doctrace-core` et `doctrace-security`, avec leurs `pom.properties`. Il n'embarque pas de bibliothèque tierce Java : Jakarta EE reste `provided`, JUnit reste de portée test. Les modules fournis par WildFly, le JDK et Keycloak ne font pas partie de ce scan du WAR.

Les deux périmètres ont chacun leur JSON avec inventaire et leur SBOM CycloneDX dans `security-reports/backend/` et `security-reports/frontend/`. Une couverture Java ou npm sans paquet provoque un échec explicite. Les deux contrôles HIGH/CRITICAL sont exécutés, même si le premier échoue, puis le script retourne un échec si l'un des deux échoue. Les tests sur fixtures confirment ces comportements; aucune vulnérabilité sans correctif n'est ignorée.

Le script SCA complet a ensuite réussi avec Trivy 0.76.0 natif : trois composants Maven (`doctrace-api`, `doctrace-core`, `doctrace-security`) et 489 paquets npm détectés, quatre rapports JSON/CycloneDX valides, aucune alerte HIGH/CRITICAL et code final 0. Sur le WAR exact du run GitHub, une comparaison réelle reproduit l'omission Java par `fs` et retrouve les trois composants avec `rootfs`, dont le contrôle HIGH/CRITICAL réussit également. La copie figée utilisée pour tester le script est identique au fichier de travail final.

### Fichiers et limites

Fichiers modifiés : `frontend/package-lock.json`, `ci/integration/run-integration.sh`, `ci/security/scan-dependencies.sh`, `.github/workflows/wildfly-integration.yml`, `ci/README.md` et ce document. Le code Java, les POM, les scripts du professeur, les workflows CI/Release et de compatibilité restent inchangés.

Les syntaxes des quatre scripts Bash, des fragments Python ajoutés et des trois YAML passent; `git diff --check` passe. Les contrôles locaux utilisent uniquement des fixtures temporaires, les artefacts construits et Trivy 0.76.0 natif téléchargé dans un dossier temporaire avec vérification du digest officiel. Aucun outil n'est ajouté au projet. Les appels Docker du script SCA sont remplacés uniquement dans le banc de test local par ce binaire, avec traduction des chemins montés.

Docker, NSS Linux, Ubuntu 24.04 et le parcours complet WildFly–Keycloak–Chromium ne sont pas disponibles sur ce poste Windows. La correction d'intégration doit donc être validée sur un nouveau run GitHub Actions : vérifier chaque étape Java/NSS, le démarrage des deux services, les smoke tests et le navigateur, ainsi que l'artefact de diagnostic en cas d'échec. Les 26 tests Java du run initial n'ont pas été relancés pour cette correction sans changement de code Java ou de POM. Aucun run distant, changement de branche, commit, push ou accès AWS n'est effectué.

## Simplification du téléchargement WildFly — 6 décembre 2026

`run-integration.sh` utilise directement `curl -fL --retry 3` sur `https://github.com/wildfly/wildfly/releases/download/${VERSION}/wildfly-${VERSION}.tar.gz`. Le script `download-wildfly.py`, devenu sans appelant, est supprimé avec son interrogation de l'API REST GitHub et son contrôle du digest de la distribution. Aucun token, fichier de checksums ou autre mécanisme de téléchargement n'est ajouté.

La version reste transmise par le workflow réutilisable : la CI choisit la version courante et `wildfly-upgrade.yml` transmet séparément les versions courante et candidate. Ces workflows restent inchangés. Le suivi `STEP wildfly-download`, l'extraction de l'archive et les diagnostics d'erreur sont conservés. La validation HTTPS de curl, les contrôles TLS/OIDC/RBAC/CSRF/SAST/SCA/Gitleaks et les SHA-256 des artefacts applicatifs restent inchangés.

Vérifications locales : `bash -n` sur les quatre scripts shell et `git diff --check` réussissent. L'exécution du bloc réel avec curl/tar simulés confirme les URL dynamiques pour `42.0.0.Final` et une candidate fictive `43.0.1.Final`, ainsi que la propagation du code HTTP d'échec de curl (22), sans extraction après échec. Une requête HEAD réelle sur l'URL directe de la version configurée `42.0.0.Final`, avec suivi des redirections et validation HTTPS active, aboutit à HTTP 200. L'archive complète et le scénario d'intégration n'ont pas été exécutés à nouveau; leur validation reste à faire dans GitHub Actions. La comparaison avec `HEAD` confirme que tous les workflows et les autres blocs de sécurité/packaging sont inchangés. Aucun commit ni push.

## Alignement Argon2id et MFA TOTP — 6 décembre 2026

Référence fournie : pipeline opérationnel, run #41, 9 jobs réussis sur 9. Les changements portent uniquement sur `run-integration.sh`, `render-config.py`, `browser-tests.py` et les deux documents CI. Aucun job ni workflow n'est ajouté ou modifié; les contrôles SAST, SCA, Gitleaks, PKCE et Release restent inchangés.

### Configuration appliquée et contrôle au runtime

- Le conteneur Keycloak 26.8.2 reçoit les options natives `--spi-password-hashing--provider-default=argon2`, puis `--spi-password-hashing--argon2--type=id`, `--memory=32768`, `--iterations=5` et `--parallelism=1` (les trois derniers noms sont également préfixés `--spi-password-hashing--argon2`). Le realm impose `hashAlgorithm(argon2) and hashIterations(5)` avant import des mots de passe fictifs.
- Le realm choisit TOTP HMAC-SHA1 / 6 chiffres / 30 secondes, Look Ahead Window 0 et `otpPolicyCodeReusable=false`. Un flux navigateur dédié contient un sous-flux obligatoire avec mot de passe puis OTP, chacun `REQUIRED`. Il n'y a pas de branche alternative permettant de sauter le second facteur.
- Chaque utilisateur fictif reçoit son propre secret Base32 aléatoire de 160 bits et un credential OTP conforme au format natif, avec `secretEncoding=BASE32`. Les mots de passe et secrets restent éphémères et masqués. Aucun utilisateur, secret ou paramètre AWS n'est lu.
- Un administrateur bootstrap technique jetable de `master`, avec mot de passe aléatoire masqué, est utilisé uniquement pour lire les métadonnées via `kcadm` sur la liaison interne du conteneur. La requête filtre `type,credentialData`; ni empreinte ni sel ni secret OTP n'est demandé. Le code vérifie les paramètres réellement stockés des deux utilisateurs, ainsi que la politique du realm, et ne publie qu'un résumé fixe. Les tests de connexion applicative passent tous par mot de passe + TOTP; le client conserve `directAccessGrantsEnabled=false`.

### Tests et stabilité

Le navigateur vérifie les cinq cas demandés : mot de passe seul sans session applicative, OTP incorrect, OTP valide, OTP expiré et réutilisation. Il conserve ensuite les assertions OIDC, rôle READER, cookies Secure/HttpOnly/SameSite, CSRF et routes API; le refus RBAC de l'utilisateur sans rôle intervient après sa MFA valide.

Les tests préparent les défis avant de choisir une fenêtre ayant au moins 25 secondes restantes. Un OTP expiré est calculé sur une fenêtre ancienne sans l'avoir utilisé, en excluant les collisions possibles avec les codes actuels/proches. Le replay utilise une seconde connexion indépendante et n'est validé comme rejet de réutilisation que si les deux réponses appartiennent à la même fenêtre. Une ambiguïté de fenêtre seule peut déclencher un nouvel essai, borné à trois; un OTP réutilisé accepté ou un autre échec n'est jamais ignoré. L'horloge du serveur n'est pas modifiée.

Les erreurs navigateur sont résumées sans traceback Playwright brut, qui pourrait contenir une URL d'action ou un code OIDC. Aucun screenshot, trace, OTP, secret, hash, sel, credential ou jeton n'est ajouté aux logs ou artefacts.

### Résultats réellement vérifiés localement

| Vérification | Résultat |
|---|---|
| Syntaxe des trois scripts Python, des fragments Python embarqués et des quatre scripts Bash; `git diff --check` | PASS |
| Générateur TOTP contre les six vecteurs SHA1 RFC 6238, avec troncature à six chiffres | PASS |
| Garde temporelle sur débuts/fins/limites de fenêtre, avec horloge de test locale | PASS : au moins 25 s restantes, aucune modification de l'horloge Keycloak |
| Import de la représentation générée, dans une copie native isolée de Keycloak 26.8.2 | PASS : realm et flux requis importés |
| Métadonnées des credentials effectivement stockés, contrôlées par le vérificateur embarqué réel | PASS : Argon2id m=32768 Kio, t=5, p=1 et TOTP SHA1/6/30 pour les deux utilisateurs; fenêtre 0, réutilisation interdite |
| Lecture du flux réellement enregistré | PASS : authentificateurs mot de passe et OTP tous deux REQUIRED |
| Formulaires OIDC réels en HTTPS, CA de test validée | PASS : mot de passe seul sans callback ni session d'identité; OTP incorrect et expiré refusés; OTP valide accepté; même OTP refusé dans une autre connexion pendant la même fenêtre |
| Second utilisateur fictif | PASS : second facteur exigé et OTP valide accepté |
| Véritable outil `kcadm` sur la liaison loopback interne, avec filtrage des métadonnées | PASS |
| Sortie d'échec navigateur avec exception contenant des secrets fictifs | PASS : seul le type d'erreur est publié, code de sortie 1 |

La fixture native utilise une copie de l'installation locale, un répertoire H2 neuf et des ports loopback; elle ne modifie pas l'installation existante. Elle est arrêtée et son répertoire, ses secrets, ses clés et ses jetons temporaires sont supprimés après vérification. Les formulaires sont vérifiés par un client HTTP avec confiance explicite dans une CA de test, sans désactiver TLS. La représentation du realm est évaluée depuis les affectations du renderer; son rendu CLI sur des chemins Linux reste à valider dans le runner. Un premier essai local a identifié une différence entre les thèmes OTP : le test utilise désormais l'attribut natif `aria-invalid=true` du champ `otp`, commun aux thèmes, plutôt qu'un identifiant de message spécifique.

### Validation restante sur GitHub Actions

Docker et NSS Linux ne sont pas disponibles sur ce poste Windows. Le scénario complet Docker Keycloak + WildFly + Chromium, incluant les nouveaux parcours Playwright et les assertions applicatives OIDC/RBAC/CSRF/cookies, doit être exécuté sur le runner Ubuntu 24.04. Les tests locaux de formulaires ne constituent pas une validation complète de ce parcours navigateur. Aucun run distant, commit ou push n'a été effectué. La configuration CI conserve Keycloak dans Docker, la base embarquée, les mêmes jobs et la validation TLS existante.


## R?organisation structurelle de la CI ? 6 d?cembre 2026

Cette intervention d?place les ressources sans changer leur comportement. Les cinq modifications locales pr?existantes (trois scripts Argon2id/MFA et deux documents CI) sont pr?serv?es. La comparaison a ?t? faite avec le contenu du disque au d?but de cette intervention, pas uniquement avec HEAD.

### Arborescence avant / apr?s

Avant (p?rim?tre CI uniquement) :

```text
.github/workflows/     3 workflows
config/                2 fichiers de version WildFly
infrastructure/ci/     version Keycloak + mod?le WildFly
scripts/ci/            7 scripts
deployment scripts/   3 originaux du professeur
docs/                 2 documents CI + documents g?n?raux
```

Apr?s :

```text
.github/workflows/     ci.yml, wildfly-integration.yml, wildfly-upgrade.yml
ci/
??? config/            wildfly-current-version.txt, wildfly-latest-version.txt, keycloak-version.txt
??? deployment/        wildfly.cli.in
??? integration/       run-integration.sh, render-config.py
??? tests/             smoke-tests.sh, browser-tests.py
??? security/          scan-dependencies.sh, sarif-gate.py
??? release/           package-release.sh
??? README.md
??? VALIDATION.md
docs/                  documents g?n?raux conserv?s
```

### D?placements et suppressions

Les anciens chemins de ce tableau sont uniquement un inventaire historique des d?placements; ils ne sont plus utilis?s par le pipeline.

| Ancien emplacement | Nouvel emplacement |
|---|---|
| `config/wildfly-current-version.txt` | `ci/config/wildfly-current-version.txt` |
| `config/wildfly-latest-version.txt` | `ci/config/wildfly-latest-version.txt` |
| `infrastructure/ci/keycloak-version.txt` | `ci/config/keycloak-version.txt` |
| `infrastructure/ci/wildfly.cli.in` | `ci/deployment/wildfly.cli.in` |
| `scripts/ci/run-integration.sh` | `ci/integration/run-integration.sh` |
| `scripts/ci/render-config.py` | `ci/integration/render-config.py` |
| `scripts/ci/smoke-tests.sh` | `ci/tests/smoke-tests.sh` |
| `scripts/ci/browser-tests.py` | `ci/tests/browser-tests.py` |
| `scripts/ci/scan-dependencies.sh` | `ci/security/scan-dependencies.sh` |
| `scripts/ci/sarif-gate.py` | `ci/security/sarif-gate.py` |
| `scripts/ci/package-release.sh` | `ci/release/package-release.sh` |
| `docs/README-CI.md` | `ci/README.md` |
| `docs/VALIDATION-CI.md` | `ci/VALIDATION.md` |

Supprim?s, sans copie ni archivage : les trois fichiers `default-host.cli`, `add-host.cli` et `add-api.cli` du professeur. L'audit avant suppression n'a identifi? aucun appel actif depuis un workflow ou un script; seules des mentions documentaires et un commentaire de provenance existent. La configuration adapt?e reste uniquement dans `ci/deployment/wildfly.cli.in`.

Les anciens dossiers de ressources, puis leurs parents devenus vides, sont supprim?s. `docs/` reste pr?sent avec ses quatre PDF et deux journaux techniques. Aucun document g?n?ral n'est d?plac? vers un nouveau dossier `doc/`.

### R?f?rences et contr?les locaux

| V?rification | R?sultat r?el |
|---|---|
| Inventaire des destinations | PASS : exactement 13 fichiers sous ci/, aucun doublon ou script de compatibilit? |
| Pr?servation du contenu et des permissions | PASS : 9 fichiers de code/configuration d?plac?s sans changement de contenu; seuls les chemins changent dans les 2 scripts d'int?gration; modes conserv?s |
| Modifications locales Argon2id/MFA | PASS : contenu initial du navigateur conserv? octet pour octet, autres scripts identiques apr?s substitution des chemins |
| Racine du d?p?t | PASS : `../..` en Bash et `parents[2]` en Python restent corrects ? la nouvelle profondeur |
| Appels internes et configurations | PASS : chemins du renderer, des tests, de la version Keycloak et du mod?le CLI r?solus |
| Syntaxes | PASS : 4 scripts Bash, 3 scripts Python et tous les blocs Python embarqu?s |
| YAML et coh?rence | PASS : 3 YAML analys?s avec Jackson YAML; jobs, needs, appels au workflow r?utilisable, inputs et chemins v?rifi?s |
| Filtres WildFly Upgrade | PASS : push et pull_request ciblent les deux fichiers ci/config/wildfly-*-version.txt; logique de comparaison et versions inchang?es |
| G?n?ration CLI + realm | PASS local : renderer complet ex?cut? avant/apr?s d?placement avec une vue POSIX des chemins et Python en mode UTF-8 sous Windows; fichiers g?n?r?s identiques octet pour octet, mod?le relocalis? effectivement lu |
| R?f?rences obsol?tes | PASS : aucune r?f?rence active aux anciens emplacements; les seuls anciens chemins restants sont ce tableau historique |
| Autres fichiers | PASS : d?pendances, versions, Java, PDF, configuration applicative et scripts de s?curit?/release inchang?s |
| Git | PASS : diff --check; HEAD, branche, index et stashes inchang?s |

Les commandes de chaque workflow n'ont re?u que des substitutions de chemins. Aucun job, seuil, d?clencheur hors chemins d?plac?s, variable, param?tre de s?curit? ou artefact n'est modifi?. Les scripts conservent leur mode Git 100644; ils sont toujours lanc?s explicitement par bash ou python3. Aucun CODEOWNERS ni attribut Git ciblant les anciens chemins n'a ?t? trouv?. Le README g?n?ral pointe vers la documentation CI centralis?e et vers le dossier g?n?ral docs/ existant. Les deux journaux g?n?raux comportent une note distinguant les anciennes r?f?rences aux scripts du professeur de la configuration CI actuelle.

### Limites et validation distante restante

Le poste disponible est Windows, sans Docker/WSL Linux, actionlint ni ShellCheck. Le contr?le de rendu utilise un adaptateur de pr?sentation des chemins POSIX uniquement dans le banc de test, avec les acc?s fichiers Windows r?els et le m?me code renderer; il ne remplace pas une ex?cution native Linux. Les premi?res tentatives du banc de test ont n?cessit? d'aligner son adaptateur pathlib et son encodage UTF-8; le code op?rationnel n'a pas ?t? adapt? ? Windows.

Le run GitHub Actions complet reste ? ex?cuter pour confirmer les builds, scans, Docker/WildFly/Keycloak, tests HTTP/TLS/PWA/OIDC/PKCE/RBAC/CSRF/cookies/Argon2id/MFA et la release sur Ubuntu. Aucun de ces r?sultats distants n'est pr?sent? comme ex?cut? pendant cette r?organisation. Aucun acc?s AWS, changement de d?pendance/version, commit ou push.

### ?tat Git apr?s intervention

L'index est laiss? intact : Git affiche les anciens chemins supprim?s et `ci/` non suivi. Les 13 nouveaux fichiers ne sont donc pas inclus dans la statistique de diff ci-dessous; cela ne signifie pas une suppression de leur contenu.

`git status --short` :

```text
 M .github/workflows/ci.yml
 M .github/workflows/wildfly-integration.yml
 M .github/workflows/wildfly-upgrade.yml
 M README.md
 D config/wildfly-current-version.txt
 D config/wildfly-latest-version.txt
 D "deployment scripts/add-api.cli"
 D "deployment scripts/add-host.cli"
 D "deployment scripts/default-host.cli"
 M docs/DocTrace_Etat_Avancement_Environnement_Packages_2026-11-24.md
 D docs/README-CI.md
 D docs/VALIDATION-CI.md
 M docs/doctrace_technical_log_environment_handover.md
 D infrastructure/ci/keycloak-version.txt
 D infrastructure/ci/wildfly.cli.in
 D scripts/ci/browser-tests.py
 D scripts/ci/package-release.sh
 D scripts/ci/render-config.py
 D scripts/ci/run-integration.sh
 D scripts/ci/sarif-gate.py
 D scripts/ci/scan-dependencies.sh
 D scripts/ci/smoke-tests.sh
?? ci/
```

`git diff --stat` :

```text
 .github/workflows/ci.yml                           |   8 +-
 .github/workflows/wildfly-integration.yml          |   2 +-
 .github/workflows/wildfly-upgrade.yml              |  12 +-
 README.md                                          |   4 +-
 config/wildfly-current-version.txt                 |   1 -
 config/wildfly-latest-version.txt                  |   1 -
deployment scripts/add-api.cli                     |  24 ----
deployment scripts/add-host.cli                    |  23 ----
deployment scripts/default-host.cli                |  32 -----
 ...Avancement_Environnement_Packages_2026-11-24.md |   2 +
docs/README-CI.md                                  |  87 -------------
docs/VALIDATION-CI.md                              | 112 ----------------
 .../doctrace_technical_log_environment_handover.md |   2 +
 infrastructure/ci/keycloak-version.txt             |   1 -
 infrastructure/ci/wildfly.cli.in                   |  36 ------
 scripts/ci/browser-tests.py                        |  54 --------
 scripts/ci/package-release.sh                      |  17 ---
 scripts/ci/render-config.py                        |  27 ----
 scripts/ci/run-integration.sh                      | 142 ---------------------
 scripts/ci/sarif-gate.py                           |  21 ---
 scripts/ci/scan-dependencies.sh                    |  39 ------
 scripts/ci/smoke-tests.sh                          |  34 -----
 22 files changed, 18 insertions(+), 663 deletions(-)
```
