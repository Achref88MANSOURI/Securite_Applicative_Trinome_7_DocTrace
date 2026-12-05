# DocTrace — kit CI DevSecOps (5 décembre 2026)

Ce kit complète le dépôt existant `Achref88MANSOURI/Securite_Applicative_Trinome_7_DocTrace`. Il ne contient pas le code applicatif complet et n'est pas un dépôt autonome. Il remplace les deux workflows existants, ajoute un workflow réutilisable et modifie uniquement la valeur du fournisseur OIDC dans le descripteur Java. Les scripts originaux de l'atelier du professeur restent dans `deployment scripts/` sans modification.

## Intégration dans le dépôt

Les 16 fichiers du kit sont intégrés dans `.github/workflows/`, `scripts/ci/`, `infrastructure/ci/`, `doctrace-api/` et `docs/`. Les deux workflows existants ont été comparés avant remplacement. La branche de travail reste `feat/bootstrap-doctrace`; aucun commit, push ou changement de stash n'est effectué par cette intégration.

Les déclenchements sur les pushes de toutes les branches sont conservés pour les deux workflows existants. Les PR vers `main` et le lancement manuel restent disponibles; le workflow de compatibilité filtre les changements des deux fichiers de version. Ces fichiers restent à `42.0.0.Final`. Le test navigateur utilise l'en-tête `X-DocTrace-CSRF` du filtre applicatif existant. Le code Java, les POM et les scripts du professeur sont conservés. Les corrections du premier run concernant le lockfile et les scripts CI sont consignées dans [VALIDATION-CI.md](VALIDATION-CI.md).

Pour examiner l'intégration, utiliser `git status` et `git diff`, puis consulter [VALIDATION-CI.md](VALIDATION-CI.md). Un premier run GitHub Actions reste nécessaire avant de rendre les contrôles obligatoires. Aucun script du kit ne se connecte à AWS.

### IMPORTANT : configuration OIDC du futur WAR de production

Le WAR actuel est inchangé sur AWS. Le prochain WAR construit avec ce kit nécessite une variable d'environnement dans le processus WildFly. Avant tout futur déploiement du nouveau WAR, ajouter dans `/etc/doctrace/wildfly.env` (sans effacer les autres variables) :

```text
OIDC_PROVIDER_URL=https://doctrace.13-62-223-149.sslip.io/auth/realms/doctrace
```

Vérifier puis redémarrer WildFly lors d'une fenêtre de maintenance avant le déploiement de ce futur WAR. Cette opération ne fait pas partie de la CI. Le choix d'une expression sans valeur par défaut évite qu'une CI mal configurée contacte Keycloak de production. La syntaxe `${env.OIDC_PROVIDER_URL}` s'appuie sur le guide officiel WildFly (voir sources). La validation runtime de cette expression fait partie du premier run.

## Flux de la CI

```
PR vers main, push sur toute branche ou lancement manuel
  ├── backend: Java 25 / mvn clean verify → WAR + rapports JUnit
  ├── frontend: Node 26 / npm ci, lint, build → dist/
  ├── secrets: Gitleaks
  ├── sast: CodeQL Java et JS/TS → SARIF + gate
  ├── sca (après backend): Trivy WAR + package-lock → JSON + SBOM
  └── version: fichier config/wildfly-current-version.txt
        backend + frontend + version
             → WildFly + Keycloak éphémères (profil CLI)
             → tests curl et Chromium
  tous les jobs réussis → release WAR + PWA + SHA256SUMS + manifeste
```

L'artefact de release est produit aussi sur les PR pour validation; il **ne constitue pas une autorisation de déployer**. Une future CD devra accepter uniquement un run réussi du workflow CI sur un commit `main` approuvé, vérifier son identité et récupérer exactement ses artefacts. La CI ne construit pas une seconde fois le WAR pour l'intégration ou la release. CodeQL réalise une compilation indépendante pour l'analyse, jamais utilisée comme artefact de déploiement.

`wildfly-upgrade.yml` compare les deux fichiers de version. Si le candidat est identique, il ne lance pas les tests. Si plus récent, il construit les artefacts une seule fois puis applique le même profil et les mêmes tests aux deux versions sur des runners séparés. Aucun changement de version sur AWS. Le workflow ne découvre pas de nouvelles versions automatiquement.

## Adaptation des scripts du professeur

| Script de l'atelier | Décision CI |
|---|---|
| `default-host.cli` | Reprise de file handler, alias, HSTS, redirection HTTPS, nosniff et cache; routage SPA ciblé sur `/dashboard` avec réécriture interne et réponse 200; exception ACME. |
| `add-host.cli` | Non utilisé: un seul virtual host dans l'architecture DocTrace. |
| `add-api.cli` | Reprise de la journalisation; pas de virtual host API supplémentaire, puisque `jboss-web.xml` fixe `/api`. Le WAR est déployé par la CLI. |

Le profil `infrastructure/ci/wildfly.cli.in` est intentionnellement conçu pour une installation vierge, jetable. Il utilise un batch et **n'est pas idempotent sur une instance existante**: le rejouer sur la VM actuelle provoquerait des conflits de ressources. Pour l'infrastructure AWS, un futur profil convergent (read-resource / add ou write-attribute) devra être construit à partir d'une exportation vérifiée de son modèle de management. La CI crée une instance vierge à chaque exécution, ce qui garantit l'absence de doublons sans complexifier le script. Ne jamais appliquer ce profil à AWS.

CORS global supprimé: `/`, `/api`, `/auth` ont la même origine. HSTS max-age 63072000 sans includeSubDomains/preload. Les logs ne contiennent pas la query string. La SPA ne doit pas absorber les erreurs API, les ressources manquantes ou les routes Keycloak. L'allowlist de routes SPA contient pour l'instant `/dashboard`; l'élargir uniquement lorsque les routes React sont définies. Le fichier de test ne prétend pas vérifier que le contenu métier du dashboard est développé.

## Environnement d'intégration

- WildFly sur `127.0.0.1:8080` et `127.0.0.1:8443`, management local 9990; jamais les ports publics AWS. Java 25.
- Keycloak 26.8.2, conteneur jetable en mode dev, loopback 8180, base de test embarquée et cache local. Le realm est généré avec deux utilisateurs fictifs et des mots de passe aléatoires. Le test ne contacte ni PostgreSQL ni Keycloak d'AWS.
- Elytron TLS 1.3, CA de test unique par run, certificat SAN localhost, confiance dans Java, curl et Chromium. Aucun `curl -k` ni `ignore_https_errors`. La CA n'est pas installée dans le magasin global du runner.
- WildFly est téléchargé directement depuis GitHub Releases avec `curl -fL --retry 3`, en utilisant la version transmise au workflow réutilisable (version courante ou candidate). Aucun appel à l'API REST GitHub ni contrôle du digest de la distribution n'est effectué. La validation HTTPS de curl reste active; les empreintes SHA-256 du WAR et de l'archive PWA produites par `package-release.sh` sont conservées.
- Les logs bruts restent dans le répertoire de travail privé, puis sont supprimés; ils ne sont pas transférés comme artefacts. `diagnostics.txt` conserve les étapes, codes de sortie et uniquement des codes/classes d'erreur autorisés, même avant les smoke tests. Les résumés de tests sont également conservés. La copie du truststore Java est rendue inscriptible; Chromium utilise une base NSS neuve dans un HOME de test, en conservant le chemin du cache Playwright installé.
- Un test TLS/HTTP passe par le vrai serveur. Un test navigateur valide OIDC et le rôle READER, les attributs de cookie, le refus d'un utilisateur sans rôle, CSRF absent/invalide/valide et la séparation des routes API et SPA. Il ne prouve pas le MFA ni le logout complet. Le test du logout vérifie seulement la ressource CSRF existante, sans suivre l'URL retournée.

## Security gates

- Gitleaks: détection de secrets Git, sans notification de PR ou upload des résultats bruts. Si le dépôt est une organisation, vérifier les exigences de licence de l'action existante.
- CodeQL: Java 25 et JS/TS, analyse security-extended; résultat SARIF local, seuil bloquant security-severity >= 7.0 ou erreur non scorée. La licence GitHub Code Security et les conditions d'usage du moteur doivent être compatibles avec le dépôt (public ou licence appropriée). Si non disponible, choisir un SAST alternatif et adapter le gate avant d'imposer le contrôle. Le workflow n'upload pas les SARIF vers l'onglet Security, seulement les artefacts GitHub Actions.
- Trivy: scan du WAR par `rootfs --pkg-types library` (le mode `fs` de Trivy 0.76 désactive les archives Java) et du lockfile npm par `fs` (y compris dev deps). Les rapports JSON et SBOM CycloneDX sont séparés dans `security-reports/backend/` et `security-reports/frontend/`; une couverture Java ou npm vide provoque un échec. Les deux périmètres bloquent HIGH/CRITICAL même sans correctif. La couverture des bibliothèques fournies par WildFly, du JDK, de Keycloak, de PostgreSQL et de l'OS nécessite un scan séparé. Les scores et les bases de vulnérabilités évoluent. Ne pas transformer un échec en succès par `continue-on-error`.
- Les tags Actions réutilisent les versions du dépôt ou des versions majeures documentées. Ils ne sont pas immuables: avant mise en production, remplacer chaque `uses` externe par un SHA de commit vérifié et figer les images par digest. Aucun digest de commit ou d'image n'a été inventé. Versions Java/Node majeures, dépendances navigateur et bases CVE ne sont pas entièrement figées. Protéger les workflows et `scripts/ci/` par review; restreindre les permissions GitHub.

## Contrôles GitHub à activer après validation

Sur `main`, exiger PR et revue. Rendre obligatoire en priorité `Release - verified artifacts` (dépend explicitement de tous les jobs), ainsi que les contrôles de build/sécurité selon les besoins. Le job release s'exécute pour vérifier explicitement les résultats amont; il échoue si un job requis échoue ou est sauté et ne publie alors aucun artefact. Vérifier les noms effectivement affichés par GitHub avant de les configurer. Ne pas exiger les checks de compatibilité déclenchés uniquement lors de changements de version pour toutes les PR. Pas de `pull_request_target`, pas de permissions AWS, pas de runner auto-hébergé en production.

## Hors périmètre de ce kit

CD AWS, `deploy.sh`/rollback, SSM, reproduction de la configuration complète de production, provisioning Ubuntu/systemd/Certbot/PostgreSQL, durcissement SG et pare-feu, restriction des hôtes, test MFA, test complet du logout, DAST avancé, tests métier non existants, persistance et migrations. La CI teste la logique ACME de routage sur un fichier fictif, pas une émission Let's Encrypt. Le renouvellement réel de production reste géré par le hook Certbot installé sur la VM. HTTP interne vers Keycloak reste le compromis déjà retenu pour SR-08, pas une conformité intégrale.

## Sources techniques consultées

- WildFly 42 Elytron: https://docs.wildfly.org/42/WildFly_Elytron_Security.html
- WildFly OIDC et variables d'environnement: https://www.wildfly.org/guides/security-oidc-openshift/
- Keycloak hostname et reverse proxy: https://www.keycloak.org/server/hostname ; https://www.keycloak.org/server/reverseproxy
- CodeQL Java 25: https://github.blog/changelog/2025-09-26-codeql-2-23-1-adds-support-for-java-25-typescript-5-9-and-swift-6-1-3/
- Trivy Java/WAR: https://www.trivy.dev/docs/latest/guide/coverage/language/java/
- Gitleaks Action: https://github.com/gitleaks/gitleaks-action
- Scripts de l'atelier semaine 4 et fichiers de la branche main DocTrace inspectés lors de la revue.
