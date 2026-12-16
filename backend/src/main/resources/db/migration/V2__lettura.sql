-- Modalità lettura: il testo incollato (o letto da un'immagine) e le domande preparate per quel testo.
ALTER TABLE tutor_session ADD COLUMN source_text TEXT;
ALTER TABLE tutor_session ADD COLUMN questions_json TEXT;
