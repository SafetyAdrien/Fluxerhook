//! Thèmes saisonniers : ils passent avant le thème choisi pendant leur période.

/// Thème saisonnier d'un jour (mois de 1 à 12, date locale de l'appareil) : `winter` du
/// 1er décembre au 15 janvier inclus, chaque année.
pub fn seasonal_theme(month: u32, day: u32) -> Option<&'static str> {
    match (month, day) {
        (12, 1..=31) | (1, 1..=15) => Some("winter"),
        _ => None,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn winter_from_december_first_to_january_fifteenth() {
        assert_eq!(seasonal_theme(11, 30), None);
        assert_eq!(seasonal_theme(12, 1), Some("winter"));
        assert_eq!(seasonal_theme(12, 25), Some("winter"));
        assert_eq!(seasonal_theme(12, 31), Some("winter"));
        assert_eq!(seasonal_theme(1, 1), Some("winter"));
        assert_eq!(seasonal_theme(1, 15), Some("winter"));
        assert_eq!(seasonal_theme(1, 16), None);
        assert_eq!(seasonal_theme(7, 14), None);
    }
}
