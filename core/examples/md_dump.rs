fn main() {
    let input = std::env::args().nth(1).unwrap_or_default();
    let p = fluxerhooks_core::fluxer_md::parse(&input, fluxerhooks_core::fluxer_md::MdContext::StandardWithJumbo);
    println!("{}", serde_json::to_string(&p.nodes).unwrap());
}
