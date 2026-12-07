//! Signature des versions publiées (scripts/release.sh) : Ed25519 sur `SHA256SUMS.txt`.
//!
//!   cargo run -q -p fluxerhooks-core --example release_sign -- keygen <clé privée>
//!     crée la clé (PKCS#8, base64, droits 600) et affiche la clé publique à mettre dans update.rs
//!   cargo run -q -p fluxerhooks-core --example release_sign -- sign <clé privée> <fichier>
//!     écrit <fichier>.sig (signature en base64)
use base64::Engine;
use base64::engine::general_purpose::STANDARD as B64;
use ring::signature::{Ed25519KeyPair, KeyPair};

fn main() {
    let args: Vec<String> = std::env::args().skip(1).collect();
    match args.iter().map(String::as_str).collect::<Vec<_>>().as_slice() {
        ["keygen", path] => {
            if std::path::Path::new(path).exists() {
                eprintln!("{path} existe déjà : clé gardée telle quelle.");
                std::process::exit(1);
            }
            let rng = ring::rand::SystemRandom::new();
            let pkcs8 = Ed25519KeyPair::generate_pkcs8(&rng).expect("génération de la clé");
            write_private(path, &B64.encode(pkcs8.as_ref()));
            let pair = Ed25519KeyPair::from_pkcs8(pkcs8.as_ref()).expect("clé");
            println!("{}", B64.encode(pair.public_key().as_ref()));
        }
        ["sign", key, file] => {
            let raw = std::fs::read_to_string(key).expect("clé privée illisible");
            let pkcs8 = B64.decode(raw.trim()).expect("clé privée en base64");
            let pair = Ed25519KeyPair::from_pkcs8(&pkcs8).expect("clé privée Ed25519");
            let data = std::fs::read(file).expect("fichier à signer illisible");
            let sig = pair.sign(&data);
            std::fs::write(format!("{file}.sig"), B64.encode(sig.as_ref()) + "\n").expect("écriture de la signature");
        }
        ["verify", file] => {
            let data = std::fs::read(file).expect("fichier illisible");
            let sig = std::fs::read_to_string(format!("{file}.sig")).expect("signature illisible");
            let ok = fluxerhooks_core::update::signature_ok(&data, &sig, fluxerhooks_core::update::UPDATE_SIGNING_KEY);
            println!("{}", if ok { "signature valide (clé de l'app)" } else { "signature INVALIDE" });
            std::process::exit(if ok { 0 } else { 1 });
        }
        ["public", key] => {
            let raw = std::fs::read_to_string(key).expect("clé privée illisible");
            let pair = Ed25519KeyPair::from_pkcs8(&B64.decode(raw.trim()).expect("base64")).expect("clé");
            println!("{}", B64.encode(pair.public_key().as_ref()));
        }
        _ => {
            eprintln!("usage : release_sign keygen <clé> | sign <clé> <fichier> | public <clé>");
            std::process::exit(2);
        }
    }
}

fn write_private(path: &str, text: &str) {
    #[cfg(unix)]
    {
        use std::io::Write;
        use std::os::unix::fs::OpenOptionsExt;
        let mut f = std::fs::OpenOptions::new().write(true).create_new(true).mode(0o600).open(path).expect("création de la clé");
        f.write_all(text.as_bytes()).expect("écriture de la clé");
    }
    #[cfg(not(unix))]
    std::fs::write(path, text).expect("écriture de la clé");
}
