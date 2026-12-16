//! Création et copie des éléments de l'éditeur.

use crate::ids::uid;
use crate::model::{DraftMessage, Embed, EmbedField, WebhookTarget};

pub fn new_field() -> EmbedField {
    EmbedField { id: uid(), ..Default::default() }
}

pub fn new_embed() -> Embed {
    Embed { id: uid(), ..Default::default() }
}

pub fn new_message() -> DraftMessage {
    DraftMessage { id: uid(), ..Default::default() }
}

pub fn new_target(url: impl Into<String>) -> WebhookTarget {
    WebhookTarget { id: uid(), url: url.into(), ..Default::default() }
}

/// Copie avec de nouveaux identifiants (« Dupliquer ») ; la copie n'édite aucun message envoyé.
pub fn clone_message(m: &DraftMessage) -> DraftMessage {
    let mut c = m.clone();
    c.id = uid();
    c.last_sent = None;
    c.reference.clear();
    c.embeds = c.embeds.iter().map(clone_embed).collect();
    for a in &mut c.attachments {
        a.id = uid();
    }
    if let Some(p) = &mut c.poll {
        p.answers.iter_mut().for_each(|a| a.id = uid());
    }
    c
}

pub fn clone_embed(e: &Embed) -> Embed {
    let mut c = e.clone();
    c.id = uid();
    for f in &mut c.fields {
        f.id = uid();
    }
    c
}

/// Déplace l'élément `index` de `delta` places ; ne fait rien si la destination sort de la liste.
pub fn move_item<T>(items: &mut [T], index: usize, delta: isize) {
    let Some(to) = index.checked_add_signed(delta) else { return };
    if index >= items.len() || to >= items.len() {
        return;
    }
    if to > index {
        items[index..=to].rotate_left(1);
    } else {
        items[to..=index].rotate_right(1);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn move_items() {
        let mut v = vec![1, 2, 3, 4];
        move_item(&mut v, 0, 2);
        assert_eq!(v, [2, 3, 1, 4]);
        move_item(&mut v, 3, -3);
        assert_eq!(v, [4, 2, 3, 1]);
        move_item(&mut v, 0, -1);
        assert_eq!(v, [4, 2, 3, 1]);
        move_item(&mut v, 3, 1);
        assert_eq!(v, [4, 2, 3, 1]);
    }

    #[test]
    fn clone_gets_new_ids() {
        let mut m = new_message();
        let mut e = new_embed();
        e.fields.push(new_field());
        m.embeds.push(e);
        m.reference = "123456".into();
        let c = clone_message(&m);
        assert_ne!(c.id, m.id);
        assert_ne!(c.embeds[0].id, m.embeds[0].id);
        assert_ne!(c.embeds[0].fields[0].id, m.embeds[0].fields[0].id);
        assert!(c.reference.is_empty());
    }
}
