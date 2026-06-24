# Encoder Dashcam — Application Encodeur/Transmetteur

Application Android (Kotlin) qui enregistre une vidéo dashcam et génère des **preuves d'intégrité cryptographiques** pour chaque frame, transmises de façon dynamique et robuste vers un backend Supabase. Réalisée dans le cadre du module **Cloud** — Master 1 MIAGE FI, Université de Haute-Alsace.

Application complémentaire : [Decoder Dashcam](https://github.com/RayyonGitHub/Decoder-Dashcam), qui vérifie l'intégrité des vidéos produites ici.

## Principe

1. **Capture** : enregistrement vidéo via CameraX (`VideoCapture<Recorder>`), production de fichiers MP4 dans le MediaStore.
2. **Segmentation dashcam** : l'enregistrement continu est automatiquement découpé en segments de 120 secondes, chacun associé à un `session_id` distinct.
3. **Extraction post-enregistrement** : chaque segment MP4 est relu via `MediaExtractor` + `MediaCodec`, et les frames sont échantillonnées à fréquence fixe (`HASH_FPS`, 10 FPS par défaut) selon des timestamps logiques déterministes — indépendants des aléas de décodage en temps réel.
4. **Normalisation I420** : chaque frame décodée est convertie en YUV420 I420 standardisé, garantissant que la même vidéo produit toujours les mêmes bytes d'entrée.
5. **Génération des hashs** :
   - `content_hash` = SHA-256(bytes I420)
   - `proof_hash` = SHA-256(index ‖ timestamp_us ‖ content_hash)
6. **Redondance** : les frames consécutives identiques sont regroupées via un compteur `repeat_count`, réduisant le volume de preuves transmises.
7. **Transmission dynamique** : les preuves sont mises en file locale persistante (JSONL) puis envoyées par lots (`UPLOAD_EVERY_N_PROOFS`) vers l'API REST Supabase (`POST /rest/v1/frame_hashes`, upsert sur `session_id, frame_index`).
8. **Tolérance aux coupures réseau** : un fichier `.offset` permet de reprendre l'upload exactement où il s'était arrêté, sans duplication.
9. **TTL** : chaque run définit un `expires_at` (2h par défaut), bornant la durée de validité logique des preuves côté serveur.

### Pourquoi pas de hashing "on-the-fly" pendant la capture ?

L'approche on-the-fly (hash pendant la capture caméra) a été écartée : instabilité de cadence (CPU/scheduler), dérive de synchronisation, couplage au réseau pouvant perturber la capture, et variabilité des formats de frames brutes. La solution retenue sépare capture (CameraX) et extraction déterministe (relecture post-enregistrement), tout en gardant une transmission dynamique grâce à la file persistante.

## Prérequis

- Android Studio (version stable)
- Android SDK 34, JDK 17
- Un appareil Android physique (recommandé) ou émulateur compatible CameraX
- Un compte et projet [Supabase](https://supabase.com)

## Configuration du projet Android

- `minSdkVersion` = 26, `targetSdkVersion` / `compileSdkVersion` = 34
- Kotlin JVM target = 17
- Permissions requises : `android.permission.CAMERA`, `android.permission.INTERNET`

## Configuration du backend Supabase

1. Créer un projet sur [supabase.com](https://supabase.com).
2. Dans l'éditeur SQL, exécuter :

```sql
create table if not exists public.frame_hashes (
  session_id uuid not null,
  frame_index integer not null,
  timestamp_us bigint not null,
  content_hash_hex text not null,
  proof_hash_hex text not null,
  repeat_count integer not null default 1,
  expires_at timestamptz not null,
  hold boolean not null default false,
  locked boolean not null default false,
  created_at timestamptz not null default now(),
  constraint frame_hashes_pk primary key (session_id, frame_index)
);

alter table public.frame_hashes disable row level security;
```

> La RLS est désactivée pour simplifier les tests. En production, il faudrait restreindre l'accès via des policies adaptées.

3. Récupérer l'URL du projet et la clé `anon` depuis *Project Settings > API*.

## Configuration de l'application

Renseigner les valeurs Supabase dans [`app/src/main/java/com/example/encoder/SupabaseConfig.kt`](app/src/main/java/com/example/encoder/SupabaseConfig.kt) :

```kotlin
object SupabaseConfig {
    const val SUPABASE_URL = "https://<PROJECT_ID>.supabase.co"
    const val SUPABASE_ANON_KEY = "<SUPABASE_ANON_KEY>"
    const val TABLE_FRAME_HASHES = "frame_hashes"
    const val UPLOAD_BATCH_SIZE = 50
}
```

⚠️ Ne jamais committer de vraie clé `anon` dans ce fichier — ce sont des valeurs placeholder à remplacer localement.

Paramètres fonctionnels dans [`Constants.kt`](app/src/main/java/com/example/encoder/Constants.kt) :

```kotlin
object Constants {
    const val HASH_FPS = 10
    const val UPLOAD_EVERY_N_PROOFS = 25
    const val TTL_MS = 2 * 60 * 60 * 1000L   // 2h
    const val SEGMENT_DURATION_MS = 120_000L // 120s
}
```

## Lancer l'application

1. Ouvrir le dossier `encoder` dans Android Studio, laisser Gradle synchroniser.
2. Lancer sur un appareil physique (recommandé pour CameraX).
3. Démarrer/arrêter l'enregistrement via l'interface ; les segments MP4 sont produits, extraits et leurs preuves envoyées vers Supabase automatiquement.

## Structure du code

| Fichier | Rôle |
|---|---|
| `CameraController.kt` | Pilotage CameraX, segmentation dashcam (120s), cycle de vie de l'enregistrement |
| `Mp4ProofExtractor.kt` | Extraction déterministe des frames depuis un MP4 (`MediaExtractor` + `MediaCodec`) |
| `I420Utils.kt` | Normalisation des frames décodées en YUV420 I420 |
| `FrameHasher.kt` | Calcul de `content_hash` et `proof_hash` (SHA-256) |
| `FrameProof.kt` | Modèle de preuve (avec `repeat_count`) |
| `LocalQueue.kt` | File locale persistante (JSONL) + gestion de l'offset d'upload |
| `HashUploader.kt` | Upload par lots vers Supabase avec reprise sur coupure réseau |
| `SessionManager.kt` | Gestion du `session_id`/`run_id` et du TTL |
| `SupabaseRestClient.kt` | Client REST Supabase (upsert des preuves) |
| `SupabaseConfig.kt` / `Constants.kt` | Configuration |

## Démo

Une vidéo de démonstration du flux complet (encodeur + décodeur) est disponible dans le repo [Decoder Dashcam](https://github.com/RayyonGitHub/Decoder-Dashcam).

## Déclaration d'utilisation de l'IA

Des outils d'intelligence artificielle (Claude, DeepSeek et ChatGPT) ont été utilisés pour assister la rédaction de la documentation et soutenir la phase de conception de l'application.
