INSERT INTO store.categories (id, name, description)
VALUES
    ('11111111-1111-4111-8111-111111111101', 'Cerâmica', 'Peças artesanais em cerâmica e barro'),
    ('11111111-1111-4111-8111-111111111102', 'Crochê e Tricô', 'Peças feitas à mão em crochê, tricô e macramê'),
    ('11111111-1111-4111-8111-111111111103', 'Decoração', 'Objetos decorativos artesanais'),
    ('11111111-1111-4111-8111-111111111104', 'Acessórios', 'Bijuterias, bolsas e acessórios artesanais'),
    ('11111111-1111-4111-8111-111111111105', 'Madeira', 'Peças e utilitários artesanais em madeira'),
    ('11111111-1111-4111-8111-111111111106', 'Costura e Tecido', 'Peças autorais em tecido, bordado e costura')
ON CONFLICT (name) DO NOTHING;
