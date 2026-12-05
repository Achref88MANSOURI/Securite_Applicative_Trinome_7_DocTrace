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

L'environnement de préparation ne dispose pas de Java 25 (Java 21 seulement), de Maven, de Docker, d'actionlint ni de ShellCheck. Aucun build Maven ou npm du projet, aucun lancement de WildFly ou Keycloak, aucune analyse Gitleaks/CodeQL/Trivy ni aucun test navigateur réel n'a été exécuté. Les assertions sont des tests à exécuter dans GitHub Actions; le résultat réel peut révéler des incompatibilités. Le digest de l'asset WildFly 42 et les images OCI doivent être résolus sur le runner; aucune valeur n'a été inventée. La configuration CLI n'a pas été validée par le parseur WildFly en local. La validation YAML ne garantit pas à elle seule la validité du workflow GitHub Actions.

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
- Ajoutés : `.github/workflows/wildfly-integration.yml`, les deux documents CI, `infrastructure/ci/keycloak-version.txt`, `infrastructure/ci/wildfly.cli.in` et les huit scripts de `scripts/ci/` (`browser-tests.py`, `download-wildfly.py`, `package-release.sh`, `render-config.py`, `run-integration.sh`, `sarif-gate.py`, `scan-dependencies.sh`, `smoke-tests.sh`).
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

Docker, actionlint et ShellCheck ne sont pas disponibles dans cette session. Le scénario complet WildFly + conteneur Keycloak + Chromium, les scans Gitleaks/CodeQL/Trivy, le téléchargement WildFly avec contrôle du digest et le rendu Linux de `render-config.py` restent à exécuter sur le runner GitHub hébergé. La validation CLI en mode administration ne démontre pas le démarrage des services TLS, des filtres Undertow ni le parcours OIDC réel. Aucun workflow distant n'a été lancé.

Le dossier temporaire annoncé n'était pas présent dans le dépôt : la source a été retrouvée dans `Downloads/DocTrace_CI_DevSecOps`. Ses 16 fichiers sont intégrés à la racine selon leur arborescence; cette copie extérieure au dépôt et son ZIP ont été laissés en place. Aucun dossier temporaire du kit ne subsiste dans le dépôt.

Avant tout futur usage du WAR sur un autre environnement, son processus WildFly devra fournir `OIDC_PROVIDER_URL`. Cette intégration ne modifie pas la configuration de production et ne déploie aucun artefact.
