# Lançamentos automáticos

Mudar um destes arquivos na `main` gera o APK e publica a release sozinho (GitHub Actions):

- `teste.md`   → app laranja (Lista TESTE), pré-lançamento, tag `android-teste-vX.Y.Z`
- `oficial.md` → app verde (Lista de Compras), versão oficial, tag `android-vX.Y.Z`

Formato: **1ª linha = versão** (ex.: `1.0.4`, sempre maior que a anterior); o resto = novidades
(aparecem na release e na janela de atualização do app).
