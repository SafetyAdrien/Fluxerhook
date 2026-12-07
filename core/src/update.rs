//! Mises à jour de l'app et journal des modifications (repris de DiscoAppHooks, `core/src/update.rs`).
//!
//! Le journal complet est embarqué dans l'app (`data/changelog.json`) : c'est aussi la seule source
//! du numéro de version (Gradle le lit pour l'APK et le paquet Linux). Les nouvelles versions sont
//! annoncées par une source qui peut être :
//! - un dépôt GitHub, `owner/repo` (liste des releases, fichier `.apk`, `.AppImage` ou `.deb`) ;
//! - l'URL d'une réponse de l'API GitHub (une release ou la liste) ;
//! - l'URL d'un manifeste simple :
//!   `{"version":"beta-0.2","date":"…","title":"…","notes":"markdown","apk_url":"https://…/app.apk",
//!     "size":123,"assets":[{"name":"FluxerHooks-beta-0.2-x86_64.AppImage","url":"…","size":456}],
//!     "checksums_url":"https://…/SHA256SUMS.txt","page_url":"https://…"}`
//!
//! Par rapport à DiscoAppHooks : une même release sert Android et Linux (chaque plateforme prend
//! son fichier), le fichier téléchargé est vérifié (taille annoncée et empreinte SHA-256 publiée
//! avec la version) avant d'être proposé à l'installation, et l'AppImage se remplace lui-même.

use std::path::Path;
use std::time::Duration;

use futures_util::StreamExt;
use serde_json::Value;
use sha2::{Digest, Sha256};
use tokio::io::AsyncWriteExt;

use crate::error::{CoreError, Result};

const CHANGELOG: &str = include_str!("../data/changelog.json");
/// Taille maximale d'un fichier de mise à jour.
pub const MAX_DOWNLOAD: u64 = 400 * 1024 * 1024;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ChangeKind {
    Feature,
    Visual,
    Change,
    Fix,
    Technical,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ChangeItem {
    pub kind: ChangeKind,
    pub text: String,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ChangelogEntry {
    pub version: String,
    pub date: String,
    pub title: String,
    /// Comptes GitHub crédités pour cette version.
    pub authors: Vec<String>,
    pub changes: Vec<ChangeItem>,
}

/// Fichier de mise à jour que la plateforme sait installer.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum AssetKind {
    /// Android, app FluxerHooks : `FluxerHooks-<version>.apk`.
    Apk,
    /// Android, app FluxerHooks Dev (`app.fluxerhooks.dev`, future Canary) : `FluxerHooks-Dev-<version>.apk`
    /// (ou `-Canary-`), signé avec la clé de l'app Dev.
    ApkDev,
    /// Linux, app lancée depuis un AppImage (remplacé puis relancé) : `FluxerHooks-<version>-x86_64.AppImage`.
    AppImage,
    /// Linux, FluxerHooks Dev (future Canary) : `FluxerHooks-Dev-<version>-x86_64.AppImage`.
    AppImageDev,
    /// Linux, app installée par le paquet .deb.
    Deb,
    /// Pas d'installation possible (app lancée depuis les sources) : page de la version seulement.
    None,
}

/// Fichier du canal Dev / Canary (nom en minuscules).
fn is_dev_asset(n: &str) -> bool {
    n.contains("-dev-") || n.contains("-canary-")
}

impl AssetKind {
    fn matches(self, name: &str) -> bool {
        let n = name.to_lowercase();
        match self {
            AssetKind::Apk => n.ends_with(".apk") && !is_dev_asset(&n),
            AssetKind::ApkDev => n.ends_with(".apk") && is_dev_asset(&n),
            AssetKind::AppImage => n.ends_with(".appimage") && !is_dev_asset(&n),
            AssetKind::AppImageDev => n.ends_with(".appimage") && is_dev_asset(&n),
            AssetKind::Deb => n.ends_with(".deb"),
            AssetKind::None => false,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct UpdateInfo {
    pub version: String,
    pub title: String,
    pub date: String,
    /// Notes de version (markdown).
    pub notes: String,
    /// Fichier de cette plateforme.
    pub asset_url: Option<String>,
    pub asset_name: Option<String>,
    pub asset_size: u64,
    /// Empreintes SHA-256 publiées avec la version (`SHA256SUMS…`), vérifiées après le téléchargement.
    pub checksums_url: Option<String>,
    pub page_url: Option<String>,
    pub prerelease: bool,
}

fn get_str<'a>(v: &'a Value, k: &str) -> Option<&'a str> {
    v.get(k).and_then(Value::as_str)
}

fn get_arr<'a>(v: &'a Value, k: &str) -> &'a [Value] {
    v.get(k).and_then(Value::as_array).map(Vec::as_slice).unwrap_or(&[])
}

fn kind_of(s: &str) -> ChangeKind {
    match s {
        "feature" => ChangeKind::Feature,
        "visual" => ChangeKind::Visual,
        "fix" => ChangeKind::Fix,
        "technical" => ChangeKind::Technical,
        _ => ChangeKind::Change,
    }
}

pub fn parse_changelog(text: &str) -> Vec<ChangelogEntry> {
    let v: Value = serde_json::from_str(text).unwrap_or(Value::Null);
    get_arr(&v, "versions")
        .iter()
        .map(|e| ChangelogEntry {
            version: get_str(e, "version").unwrap_or("?").into(),
            date: get_str(e, "date").unwrap_or("").into(),
            title: get_str(e, "title").unwrap_or("").into(),
            authors: get_arr(e, "authors").iter().filter_map(|a| a.as_str().map(String::from)).collect(),
            changes: get_arr(e, "changes")
                .iter()
                .map(|c| ChangeItem { kind: kind_of(get_str(c, "kind").unwrap_or("change")), text: get_str(c, "text").unwrap_or("").into() })
                .collect(),
        })
        .collect()
}

/// Journal embarqué, version la plus récente en tête.
pub fn changelog() -> Vec<ChangelogEntry> {
    parse_changelog(CHANGELOG)
}

/// Version de l'app : la plus récente du journal (Gradle lit la même).
pub fn app_version() -> String {
    changelog().into_iter().next().map(|e| e.version).unwrap_or_else(|| "?".into())
}

/// Étape de publication : une préversion passe avant la version finale aux mêmes numéros
/// (`beta-0.1` < `0.1`).
fn stage(label: &str) -> u64 {
    let l = label.to_lowercase();
    if l.contains("alpha") {
        0
    } else if l.contains("beta") || l.contains("bêta") {
        1
    } else if l.contains("rc") || l.contains("pre") {
        2
    } else {
        3
    }
}

/// Lit `v1.2.3`, `1.2`, `1.2.3-beta`, `beta-0.1` en `[nombres…], étape` comparables.
pub fn version_tuple(v: &str) -> (Vec<u64>, u64) {
    let v = v.trim();
    let numbers: Vec<u64> = v.split(|c: char| !c.is_ascii_digit()).filter(|p| !p.is_empty()).take(4).map(|p| p.parse().unwrap_or(0)).collect();
    let label: String = v.chars().filter(|c| c.is_alphabetic()).collect();
    let label = label.trim_start_matches(['v', 'V']);
    (numbers, if label.is_empty() { 3 } else { stage(label) })
}

pub fn is_newer(candidate: &str, current: &str) -> bool {
    let ((mut a, sa), (mut b, sb)) = (version_tuple(candidate), version_tuple(current));
    let n = a.len().max(b.len());
    a.resize(n, 0);
    b.resize(n, 0);
    (a, sa) > (b, sb)
}

/// `versionCode` Android d'une version (même formule que le script Gradle).
pub fn version_code(v: &str) -> u64 {
    let (mut n, st) = version_tuple(v);
    n.resize(3, 0);
    (n[0] * 10_000 + n[1] * 100 + n[2]) * 10 + st
}

fn feed_url(source: &str) -> Option<String> {
    let s = source.trim();
    if s.is_empty() {
        return None;
    }
    if s.starts_with("http://") || s.starts_with("https://") {
        return Some(s.into());
    }
    let mut parts = s.split('/');
    match (parts.next(), parts.next(), parts.next()) {
        // la liste (et non /latest, qui ignore les préversions comme les bêtas)
        (Some(o), Some(r), None) if !o.is_empty() && !r.is_empty() => Some(format!("https://api.github.com/repos/{o}/{r}/releases?per_page=10")),
        _ => None,
    }
}

/// `v1.2` → `1.2` ; une étiquette sans chiffre après le `v` reste telle quelle.
fn clean_version(tag: &str) -> String {
    tag.strip_prefix(['v', 'V']).filter(|t| t.starts_with(|c: char| c.is_ascii_digit())).unwrap_or(tag).into()
}

/// Lit une release GitHub, une liste de releases (la plus récente publiée l'emporte) ou un manifeste,
/// avec le fichier de la plateforme [`AssetKind`].
pub fn parse_feed(v: &Value, kind: AssetKind) -> Option<UpdateInfo> {
    if let Some(list) = v.as_array() {
        return list
            .iter()
            .filter(|r| !r.get("draft").and_then(Value::as_bool).unwrap_or(false))
            .filter_map(|r| parse_feed(r, kind))
            .reduce(|best, u| if is_newer(&u.version, &best.version) { u } else { best });
    }
    if let Some(tag) = get_str(v, "tag_name") {
        let assets = get_arr(v, "assets");
        let asset = assets.iter().find(|a| get_str(a, "name").is_some_and(|n| kind.matches(n)));
        // les empreintes, pas leur signature (`SHA256SUMS.txt.sig`, lue à côté)
        let sums = assets.iter().find(|a| get_str(a, "name").is_some_and(|n| n.to_uppercase().starts_with("SHA256SUMS") && !n.to_lowercase().ends_with(".sig")));
        return Some(UpdateInfo {
            version: clean_version(tag),
            title: get_str(v, "name").unwrap_or(tag).into(),
            date: get_str(v, "published_at").unwrap_or("").chars().take(10).collect(),
            notes: get_str(v, "body").unwrap_or("").into(),
            asset_url: asset.and_then(|a| get_str(a, "browser_download_url")).map(Into::into),
            asset_name: asset.and_then(|a| get_str(a, "name")).map(Into::into),
            asset_size: asset.and_then(|a| a.get("size")).and_then(Value::as_u64).unwrap_or(0),
            checksums_url: sums.and_then(|a| get_str(a, "browser_download_url")).map(Into::into),
            page_url: get_str(v, "html_url").map(Into::into),
            prerelease: v.get("prerelease").and_then(Value::as_bool).unwrap_or(false),
        });
    }
    let version = get_str(v, "version")?;
    // Fichiers du manifeste : `assets`, ou `apk_url` + `size` (format de DiscoAppHooks).
    let mut files: Vec<(String, String, u64)> = get_arr(v, "assets")
        .iter()
        .filter_map(|a| Some((get_str(a, "name")?.to_string(), get_str(a, "url")?.to_string(), a.get("size").and_then(Value::as_u64).unwrap_or(0))))
        .collect();
    if let Some(apk) = get_str(v, "apk_url") {
        let name = apk.rsplit('/').next().unwrap_or("update.apk");
        let name = if name.to_lowercase().ends_with(".apk") { name.to_string() } else { "update.apk".into() };
        files.push((name, apk.into(), v.get("size").and_then(Value::as_u64).unwrap_or(0)));
    }
    let file = files.into_iter().find(|(n, _, _)| kind.matches(n));
    Some(UpdateInfo {
        version: clean_version(version),
        title: get_str(v, "title").unwrap_or("").into(),
        date: get_str(v, "date").unwrap_or("").into(),
        notes: get_str(v, "notes").unwrap_or("").into(),
        asset_name: file.as_ref().map(|f| f.0.clone()),
        asset_url: file.as_ref().map(|f| f.1.clone()),
        asset_size: file.as_ref().map(|f| f.2).unwrap_or(0),
        checksums_url: get_str(v, "checksums_url").map(Into::into),
        page_url: get_str(v, "page_url").map(Into::into),
        prerelease: v.get("prerelease").and_then(Value::as_bool).unwrap_or(false),
    })
}

/// Client HTTP des mises à jour (GitHub exige un User-Agent).
pub fn client(platform: &str) -> Result<reqwest::Client> {
    Ok(reqwest::Client::builder()
        .user_agent(crate::net::user_agent(platform))
        .connect_timeout(Duration::from_secs(15))
        .read_timeout(Duration::from_secs(60))
        .tls_backend_preconfigured(crate::net::http_tls())
        .build()?)
}

fn http_error(what: &str, status: reqwest::StatusCode) -> CoreError {
    CoreError::Network(format!("{what} : HTTP {}", status.as_u16()))
}

/// Version plus récente que `current`, ou `None` si l'app est à jour.
pub async fn check(client: &reqwest::Client, source: &str, current: &str, kind: AssetKind) -> Result<Option<UpdateInfo>> {
    let url = feed_url(source).ok_or(CoreError::Invalid("update_source_missing"))?;
    let res = client.get(&url).header("Accept", "application/vnd.github+json, application/json").timeout(Duration::from_secs(30)).send().await?;
    match res.status() {
        // aucune release publiée pour l'instant
        reqwest::StatusCode::NOT_FOUND => return Ok(None),
        s if !s.is_success() => return Err(http_error("Serveur de mises à jour", s)),
        _ => {}
    }
    let v: Value = serde_json::from_str(&res.text().await?)?;
    Ok(parse_feed(&v, kind).filter(|u| is_newer(&u.version, current)))
}

/// Flux Atom des releases d'une source `owner/repo` : jamais mis en cache par github.com et sans
/// limite d'appels, il peut être consulté toutes les quelques secondes.
fn atom_url(source: &str) -> Option<String> {
    let s = source.trim();
    if s.contains("://") {
        return None;
    }
    let (o, r) = s.split_once('/')?;
    (!o.is_empty() && !r.is_empty() && !r.contains('/')).then(|| format!("https://github.com/{o}/{r}/releases.atom"))
}

/// Étiquette de la release la plus récente d'un flux Atom de GitHub.
pub fn parse_atom_latest(xml: &str) -> Option<String> {
    let entry = &xml[xml.find("<entry")?..];
    let id = &entry[entry.find("<id>")? + 4..];
    let id = &id[..id.find("</id>")?];
    // tag:github.com,2008:Repository/123456/<étiquette>
    let rest = id.split_once("Repository/")?.1;
    let tag = rest.split_once('/')?.1.trim();
    (!tag.is_empty()).then(|| tag.to_string())
}

/// Sondage léger : l'étiquette de la release la plus récente, ou `None` si la source n'est pas
/// un dépôt GitHub (l'appelant se rabat alors sur [`check`], moins souvent).
pub async fn latest_tag(client: &reqwest::Client, source: &str) -> Result<Option<String>> {
    let Some(url) = atom_url(source) else { return Ok(None) };
    let res = client.get(&url).header("Accept", "application/atom+xml").timeout(Duration::from_secs(20)).send().await?;
    if !res.status().is_success() {
        return Err(http_error("Flux des versions", res.status()));
    }
    Ok(parse_atom_latest(&res.text().await?))
}

/// Clé publique Ed25519 qui signe `SHA256SUMS.txt` à chaque version (scripts/release.sh ; la clé
/// privée reste sur le poste qui publie). Une mise à jour sans signature valide n'est pas installée.
pub const UPDATE_SIGNING_KEY: &str = "Vn6ca/AMN+yafW0YyoPqkXErbYpiagXueXEOibVRiWg=";

/// La signature (base64) de `data` est celle de la clé publique `key` (base64).
pub fn signature_ok(data: &[u8], signature_b64: &str, key_b64: &str) -> bool {
    use base64::Engine;
    let b64 = base64::engine::general_purpose::STANDARD;
    let (Ok(sig), Ok(key)) = (b64.decode(signature_b64.trim()), b64.decode(key_b64.trim())) else { return false };
    ring::signature::UnparsedPublicKey::new(&ring::signature::ED25519, key).verify(data, &sig).is_ok()
}

/// Empreinte SHA-256 de `name` dans un fichier `SHA256SUMS` (`<hex>  <nom>` ou `<hex> *<nom>`).
pub fn checksum_for(sums: &str, name: &str) -> Option<String> {
    sums.lines().find_map(|line| {
        let (hash, file) = line.trim().split_once(char::is_whitespace)?;
        let file = file.trim().trim_start_matches('*');
        let file = file.rsplit('/').next().unwrap_or(file);
        (file == name && hash.len() == 64 && hash.chars().all(|c| c.is_ascii_hexdigit())).then(|| hash.to_lowercase())
    })
}

/// Télécharge `url` vers `dest` en passant par `dest.part` (lisible pendant le téléchargement : la
/// progression se lit sur sa taille), vérifie la taille annoncée et l'empreinte publiée, puis le
/// renomme. Renvoie la taille téléchargée.
pub async fn download(
    client: &reqwest::Client,
    url: &str,
    dest: &Path,
    expected_size: u64,
    checksums_url: Option<&str>,
    asset_name: Option<&str>,
) -> Result<u64> {
    download_signed_by(client, url, dest, expected_size, checksums_url, asset_name, UPDATE_SIGNING_KEY).await
}

/// [download] avec une clé publique donnée (tests).
async fn download_signed_by(
    client: &reqwest::Client,
    url: &str,
    dest: &Path,
    expected_size: u64,
    checksums_url: Option<&str>,
    asset_name: Option<&str>,
    key: &str,
) -> Result<u64> {
    // sans empreintes signées, rien n'est téléchargé
    let (Some(sums_url), Some(name)) = (checksums_url, asset_name) else {
        return Err(CoreError::Invalid("update_unsigned"));
    };
    let part = dest.with_file_name(format!("{}.part", dest.file_name().and_then(|n| n.to_str()).unwrap_or("update")));
    let res = client.get(url).send().await?;
    if !res.status().is_success() {
        return Err(http_error("Téléchargement", res.status()));
    }
    if res.content_length().is_some_and(|n| n > MAX_DOWNLOAD) {
        return Err(CoreError::Invalid("update_too_large"));
    }
    if let Some(parent) = dest.parent() {
        tokio::fs::create_dir_all(parent).await?;
    }
    let mut file = tokio::fs::File::create(&part).await?;
    let mut hasher = Sha256::new();
    let mut total = 0u64;
    let mut stream = res.bytes_stream();
    let result: Result<()> = async {
        while let Some(chunk) = stream.next().await {
            let chunk = chunk?;
            total += chunk.len() as u64;
            if total > MAX_DOWNLOAD {
                return Err(CoreError::Invalid("update_too_large"));
            }
            hasher.update(&chunk);
            file.write_all(&chunk).await?;
        }
        file.flush().await?;
        file.sync_all().await?;
        Ok(())
    }
    .await;
    drop(file);
    let fail = |e: CoreError| async {
        let _ = tokio::fs::remove_file(&part).await;
        Err(e)
    };
    if let Err(e) = result {
        return fail(e).await;
    }
    if expected_size > 0 && total != expected_size {
        return fail(CoreError::Invalid("update_incomplete")).await;
    }
    let fetch = |u: String| async move {
        let r = client.get(&u).timeout(Duration::from_secs(30)).send().await?;
        if !r.status().is_success() {
            return Err(http_error("Empreintes de la version", r.status()));
        }
        Ok(r.text().await?)
    };
    let (sums, sig) = match (fetch(sums_url.to_string()).await, fetch(format!("{sums_url}.sig")).await) {
        (Ok(s), Ok(g)) => (s, g),
        (Err(e), _) => return fail(e).await,
        (_, Err(_)) => return fail(CoreError::Invalid("update_unsigned")).await,
    };
    // empreintes signées par la clé de FluxerHooks, puis empreinte du fichier obligatoire
    if !signature_ok(sums.as_bytes(), &sig, key) {
        return fail(CoreError::Invalid("update_bad_signature")).await;
    }
    match checksum_for(&sums, name) {
        Some(expected) if hex::encode(hasher.finalize()) == expected => {}
        Some(_) => return fail(CoreError::Invalid("update_checksum_mismatch")).await,
        None => return fail(CoreError::Invalid("update_unsigned")).await,
    }
    tokio::fs::rename(&part, dest).await?;
    Ok(total)
}

/// Client des mises à jour, gardé par l'app (connexions réutilisées entre deux sondages).
#[derive(Clone)]
pub struct Updater {
    client: reqwest::Client,
}

impl Updater {
    pub fn new(platform: &str) -> Result<Self> {
        Ok(Self { client: client(platform)? })
    }

    pub async fn check(&self, source: &str, current: &str, kind: AssetKind) -> Result<Option<UpdateInfo>> {
        check(&self.client, source, current, kind).await
    }

    pub async fn latest_tag(&self, source: &str) -> Result<Option<String>> {
        latest_tag(&self.client, source).await
    }

    pub async fn download(&self, url: &str, dest: &Path, expected_size: u64, checksums_url: Option<&str>, asset_name: Option<&str>) -> Result<u64> {
        download(&self.client, url, dest, expected_size, checksums_url, asset_name).await
    }
}

/// Remplace l'AppImage `target` (celui qui tourne) par la version téléchargée : copie à côté de
/// lui, droits d'exécution, puis renommage atomique. Le processus en cours garde l'ancien fichier
/// ouvert jusqu'à sa fermeture ; le chemin (raccourcis, lanceurs) ne change pas.
pub fn install_appimage(downloaded: &Path, target: &Path) -> Result<()> {
    let dir = target.parent().ok_or(CoreError::Invalid("bad_appimage_path"))?;
    let name = target.file_name().and_then(|n| n.to_str()).ok_or(CoreError::Invalid("bad_appimage_path"))?;
    let tmp = dir.join(format!(".{name}.update"));
    let res = (|| -> Result<()> {
        std::fs::copy(downloaded, &tmp)?;
        #[cfg(unix)]
        {
            use std::os::unix::fs::PermissionsExt;
            std::fs::set_permissions(&tmp, std::fs::Permissions::from_mode(0o755))?;
        }
        std::fs::File::open(&tmp)?.sync_all()?;
        std::fs::rename(&tmp, target)?;
        Ok(())
    })();
    if res.is_err() {
        let _ = std::fs::remove_file(&tmp);
    }
    res?;
    let _ = std::fs::remove_file(downloaded);
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn atom_feed_gives_newest_tag() {
        let xml = r#"<?xml version="1.0"?><feed><id>tag:github.com,2008:https://github.com/o/r/releases</id>
            <entry><id>tag:github.com,2008:Repository/1473469874/beta-0.10</id><title>x</title></entry>
            <entry><id>tag:github.com,2008:Repository/1473469874/beta-0.9</id></entry></feed>"#;
        assert_eq!(parse_atom_latest(xml).as_deref(), Some("beta-0.10"));
        assert_eq!(parse_atom_latest("<feed></feed>"), None);
        assert_eq!(atom_url("SafetyAdrien/Fluxerhook").as_deref(), Some("https://github.com/SafetyAdrien/Fluxerhook/releases.atom"));
        assert_eq!(atom_url("https://example.com/manifest.json"), None);
    }

    /// Le vrai dépôt de la version Rust (celui de gradle.properties), lu comme le fait l'app : flux
    /// des versions, puis liste des releases. Sans release publiée, l'app se dit à jour.
    #[tokio::test]
    #[ignore = "réseau"]
    async fn reads_live_feed() {
        const REPO: &str = "SafetyAdrien/Fluxerhook";
        let up = Updater::new("test").unwrap();
        let tag = up.latest_tag(REPO).await.unwrap();
        let current = up.check(REPO, &app_version(), AssetKind::Apk).await.unwrap();
        assert!(current.as_ref().is_none_or(|u| is_newer(&u.version, &app_version())), "{current:?}");
        let old = up.check(REPO, "beta-0.0.1", AssetKind::Apk).await.unwrap();
        let dev = up.check(REPO, "beta-0.0.1", AssetKind::ApkDev).await.unwrap();
        println!("dernier tag : {tag:?} ; plus récent que beta-0.0.1 : {:?}", old.map(|u| (u.version, u.asset_name)));
        println!("FluxerHooks Dev : {:?}", dev.map(|u| (u.version, u.asset_name, u.asset_size)));
    }

    #[test]
    fn bundled_changelog_is_valid_and_sorted() {
        let c = changelog();
        assert!(!c.is_empty());
        assert!(c.iter().all(|e| !e.changes.is_empty() && !e.date.is_empty()));
        for w in c.windows(2) {
            assert!(is_newer(&w[0].version, &w[1].version), "{} doit être plus récente que {}", w[0].version, w[1].version);
        }
        assert_eq!(app_version(), c[0].version);
        // l'app remplace l'ancienne app Android (versionCode 18) comme une mise à jour
        assert!(version_code(&app_version()) > 18);
    }

    #[test]
    fn versions() {
        assert!(is_newer("v0.2.0", "0.1.9"));
        assert!(is_newer("1.0", "0.9.9"));
        assert!(!is_newer("0.2.0", "0.2"));
        assert!(!is_newer("0.2.0-beta", "0.2.0"));
        assert!(is_newer("0.10.0", "0.9.0"));
        assert!(is_newer("beta-0.2", "beta-0.1"));
        assert!(is_newer("0.1", "beta-0.1"));
        assert!(is_newer("beta-0.1.1", "beta-0.1"));
        assert!(!is_newer("beta-0.1", "beta-0.1"));
        assert!(is_newer("rc-0.1", "beta-0.1"));
        assert!(!is_newer("beta-0.1-dev", "beta-0.1"));
        assert_eq!(version_code("beta-0.1"), 1001);
        assert_eq!(version_code("0.1.0"), 1003);
        assert!(version_code("beta-0.2") > version_code("0.1.0"));
        // releases de l'ancienne app, dans le même dépôt : jamais proposées
        for old in ["mobile-b0.0.17", "desktop-b0.0.5", "mobile-latest", "desktop-latest"] {
            assert!(!is_newer(old, "beta-0.1"), "{old}");
        }
    }

    #[test]
    fn feeds() {
        assert_eq!(feed_url("me/app").as_deref(), Some("https://api.github.com/repos/me/app/releases?per_page=10"));
        assert_eq!(feed_url("https://x.y/u.json").as_deref(), Some("https://x.y/u.json"));
        assert!(feed_url("").is_none());
        let list = json!([
            {"tag_name":"beta-0.2","draft":true},
            {"tag_name":"beta-0.1","prerelease":true},
            {"tag_name":"beta-0.1.1","prerelease":true,"name":"x"},
            {"tag_name":"mobile-latest","name":"FluxerHooks-beta-0.0.17"}
        ]);
        let best = parse_feed(&list, AssetKind::Apk).unwrap();
        assert_eq!(best.version, "beta-0.1.1");
        assert!(best.prerelease);
        assert_eq!(parse_feed(&json!({"tag_name":"beta-0.2"}), AssetKind::Apk).unwrap().version, "beta-0.2");

        let gh = json!({"tag_name":"v0.3.0","name":"Big","body":"- new","html_url":"https://gh/r",
            "published_at":"2026-12-01T10:00:00Z",
            "assets":[{"name":"notes.txt"},
                {"name":"FluxerHooks-0.3.0.apk","browser_download_url":"https://gh/a.apk","size":42},
                {"name":"FluxerHooks-0.3.0-x86_64.AppImage","browser_download_url":"https://gh/a.AppImage","size":43},
                {"name":"fluxerhooks_0.3.0_amd64.deb","browser_download_url":"https://gh/a.deb","size":44},
                {"name":"SHA256SUMS.txt","browser_download_url":"https://gh/sums"}]});
        let u = parse_feed(&gh, AssetKind::Apk).unwrap();
        assert_eq!(u.version, "0.3.0");
        assert_eq!(u.asset_url.as_deref(), Some("https://gh/a.apk"));
        assert_eq!(u.asset_size, 42);
        assert_eq!(u.date, "2026-12-01");
        assert_eq!(u.checksums_url.as_deref(), Some("https://gh/sums"));
        assert_eq!(parse_feed(&gh, AssetKind::AppImage).unwrap().asset_name.as_deref(), Some("FluxerHooks-0.3.0-x86_64.AppImage"));
        assert_eq!(parse_feed(&gh, AssetKind::Deb).unwrap().asset_size, 44);
        assert!(parse_feed(&gh, AssetKind::ApkDev).unwrap().asset_url.is_none(), "pas d'APK Dev dans cette release");
        // release avec les fichiers Dev : chaque canal prend le sien, quel que soit l'ordre
        let both = json!({"tag_name":"beta-0.4","assets":[
            {"name":"FluxerHooks-Dev-beta-0.4.apk","browser_download_url":"https://gh/dev.apk","size":1},
            {"name":"FluxerHooks-Dev-beta-0.4-x86_64.AppImage","browser_download_url":"https://gh/dev.AppImage","size":2},
            {"name":"FluxerHooks-beta-0.4.apk","browser_download_url":"https://gh/a.apk","size":3},
            {"name":"FluxerHooks-beta-0.4-x86_64.AppImage","browser_download_url":"https://gh/a.AppImage","size":4}]});
        let url = |k| parse_feed(&both, k).unwrap().asset_url.unwrap();
        assert_eq!(url(AssetKind::Apk), "https://gh/a.apk");
        assert_eq!(url(AssetKind::ApkDev), "https://gh/dev.apk");
        assert_eq!(url(AssetKind::AppImage), "https://gh/a.AppImage");
        assert_eq!(url(AssetKind::AppImageDev), "https://gh/dev.AppImage");
        assert!(parse_feed(&gh, AssetKind::None).unwrap().asset_url.is_none());

        let m = parse_feed(&json!({"version":"0.3.1","apk_url":"https://h/x.apk","size":7}), AssetKind::Apk).unwrap();
        assert_eq!(m.version, "0.3.1");
        assert_eq!((m.asset_url.as_deref(), m.asset_size), (Some("https://h/x.apk"), 7));
        let m = parse_feed(&json!({"version":"0.3.1","assets":[{"name":"a.AppImage","url":"https://h/a","size":9}]}), AssetKind::AppImage).unwrap();
        assert_eq!(m.asset_url.as_deref(), Some("https://h/a"));
        assert!(parse_feed(&json!({"nope":1}), AssetKind::Apk).is_none());
    }

    #[test]
    fn checksums() {
        let h = "a".repeat(64);
        let sums = format!("{h}  FluxerHooks-beta-0.2.apk\n{}  *dist/FluxerHooks-beta-0.2-x86_64.AppImage\n", "B".repeat(64));
        assert_eq!(checksum_for(&sums, "FluxerHooks-beta-0.2.apk"), Some(h));
        assert_eq!(checksum_for(&sums, "FluxerHooks-beta-0.2-x86_64.AppImage"), Some("b".repeat(64)));
        assert_eq!(checksum_for(&sums, "other.deb"), None);
    }

    #[tokio::test]
    async fn download_checks_size_and_checksum() {
        use wiremock::matchers::path;
        use wiremock::{Mock, MockServer, ResponseTemplate};
        let server = MockServer::start().await;
        let body = b"nouvelle version".to_vec();
        let good = hex::encode(Sha256::digest(&body));
        use base64::Engine;
        use ring::signature::KeyPair;
        let b64 = base64::engine::general_purpose::STANDARD;
        let pkcs8 = ring::signature::Ed25519KeyPair::generate_pkcs8(&ring::rand::SystemRandom::new()).unwrap();
        let pair = ring::signature::Ed25519KeyPair::from_pkcs8(pkcs8.as_ref()).unwrap();
        let key = b64.encode(pair.public_key().as_ref());
        let sign = |t: &str| b64.encode(pair.sign(t.as_bytes()).as_ref());
        let sums = format!("{good}  app.apk\n");
        let bad = format!("{}  app.apk\n", "0".repeat(64));
        Mock::given(path("/app.apk")).respond_with(ResponseTemplate::new(200).set_body_bytes(body.clone())).mount(&server).await;
        Mock::given(path("/sums")).respond_with(ResponseTemplate::new(200).set_body_string(sums.clone())).mount(&server).await;
        Mock::given(path("/sums.sig")).respond_with(ResponseTemplate::new(200).set_body_string(sign(&sums))).mount(&server).await;
        Mock::given(path("/bad-sums")).respond_with(ResponseTemplate::new(200).set_body_string(bad.clone())).mount(&server).await;
        Mock::given(path("/bad-sums.sig")).respond_with(ResponseTemplate::new(200).set_body_string(sign(&bad))).mount(&server).await;
        // empreintes modifiées après signature
        Mock::given(path("/forged")).respond_with(ResponseTemplate::new(200).set_body_string(sums.replace("app.apk", "app.apk\nx  y"))).mount(&server).await;
        Mock::given(path("/forged.sig")).respond_with(ResponseTemplate::new(200).set_body_string(sign(&sums))).mount(&server).await;
        Mock::given(path("/nosig")).respond_with(ResponseTemplate::new(200).set_body_string(sums.clone())).mount(&server).await;
        let dir = std::env::temp_dir().join(format!("fh-update-{}", std::process::id()));
        let dest = dir.join("app.apk");
        let c = client("test").unwrap();
        let url = format!("{}/app.apk", server.uri());

        let sums_url = |p: &str| format!("{}/{p}", server.uri());
        let n = download_signed_by(&c, &url, &dest, body.len() as u64, Some(&sums_url("sums")), Some("app.apk"), &key).await.unwrap();
        assert_eq!(n, body.len() as u64);
        assert_eq!(std::fs::read(&dest).unwrap(), body);

        let e = download_signed_by(&c, &url, &dest, 0, Some(&sums_url("bad-sums")), Some("app.apk"), &key).await.unwrap_err();
        assert!(matches!(e, CoreError::Invalid("update_checksum_mismatch")));
        let e = download_signed_by(&c, &url, &dest, 0, Some(&sums_url("forged")), Some("app.apk"), &key).await.unwrap_err();
        assert!(matches!(e, CoreError::Invalid("update_bad_signature")));
        let e = download_signed_by(&c, &url, &dest, 0, Some(&sums_url("nosig")), Some("app.apk"), &key).await.unwrap_err();
        assert!(matches!(e, CoreError::Invalid("update_unsigned")), "pas de signature : refusé");
        let e = download_signed_by(&c, &url, &dest, 0, Some(&sums_url("sums")), Some("other.apk"), &key).await.unwrap_err();
        assert!(matches!(e, CoreError::Invalid("update_unsigned")), "fichier absent des empreintes : refusé");
        let e = download(&c, &url, &dest, 0, Some(&sums_url("sums")), Some("app.apk")).await.unwrap_err();
        assert!(matches!(e, CoreError::Invalid("update_bad_signature")), "autre clé que celle de FluxerHooks : refusé");
        let e = download(&c, &url, &dest, 999, None, None).await.unwrap_err();
        assert!(matches!(e, CoreError::Invalid("update_unsigned")));
        let e = download_signed_by(&c, &url, &dest, 999, Some(&sums_url("sums")), Some("app.apk"), &key).await.unwrap_err();
        assert!(matches!(e, CoreError::Invalid("update_incomplete")));
        assert!(!dir.join("app.apk.part").exists(), "le fichier partiel est supprimé");

        // AppImage remplacé sur place, exécutable, téléchargement supprimé
        let target = dir.join("FluxerHooks.AppImage");
        std::fs::write(&target, b"ancienne").unwrap();
        install_appimage(&dest, &target).unwrap();
        assert_eq!(std::fs::read(&target).unwrap(), body);
        assert!(!dest.exists());
        #[cfg(unix)]
        {
            use std::os::unix::fs::PermissionsExt;
            assert_eq!(std::fs::metadata(&target).unwrap().permissions().mode() & 0o111, 0o111);
        }
        let _ = std::fs::remove_dir_all(&dir);
    }
}
