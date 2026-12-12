# App Lista de Compras (Android)

App de lista de compras para o celular. É o que os usuários instalam.

- Os usuários baixam o `.apk` na página de **Releases** deste repositório.
- O app procura versões novas aqui mesmo (tags `android-vX.Y.Z` = oficial, `android-teste-vX.Y.Z` = teste).
- O catálogo de produtos é mantido pelo software do administrador, em outro repositório (privado).

## Estrutura
- `app/`: código do app (Kotlin + Jetpack Compose).
- `app/src/main/res/drawable/ic_p_*.xml`: figuras dos produtos e das categorias.
- `app/src/teste/`: o que muda no app de TESTE (ícone e barra laranja, nome "Lista TESTE").
- `.github/workflows/android.yml`: gera o `.apk` assinado e publica a Release quando você cria uma tag.

## Situação
O app vai ser refeito para o **Firebase** (login com a conta Google, listas compartilhadas por e-mail ou grupo,
encerrar compra parcial, comprar de novo). O código atual ainda é da versão antiga, com OneDrive.
