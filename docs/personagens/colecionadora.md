# Ficha de arte: Colecionadora (`COLECIONADORA`)

Robô **Dama** — "Canastra boa é canastra limpa, meu bem." Regras e níveis em `definition.md` §14.5.
Convenções de arquivo, formato e checklist: [README.md](README.md).

## Descrição visual (vale para os 3 níveis)
- Madura (não idosa), elegante, corpo cheio e postura de rainha.
- Cabelo prateado em coque alto, brincos grandes.
- Xale e luvas creme (obrigatórios em todas as poses); fones dourados e broche de coroa.
- **Cor dominante da pele:** rubi (~345-360° de matiz).

## Estilo de jogo (preferências; não mudam regra)
Perfeccionista: quer pontos, não pressa. Guarda o coringa para não sujar canastra e prefere completar o jogo a bater logo. Ponto fraco: pode ser surpreendida por uma batida rápida.

Intenção dos ajustes no `:ai` (`PlayStyle.PERFECCIONISTA`): muito mais cuidado com o coringa, mais vontade de baixar e formar canastras, menos pressa de bater.

## Nomes (reserva para os jogadores online; não são sorteados para os robôs)
Teresa, Regina, Vera, Lúcia, Márcia, Sônia, Célia, Rosana, Eliane, Marta

## Níveis (mesmo desenho-base, sinais de experiência crescentes)
- Iniciante: xale liso, brincos simples; 1 estrela.
- Maduro: xale bordado, broche dourado trabalhado; 2 estrelas.
- Sênior: xale com fios de ouro, brincos com pedras, tiara; 3 estrelas.

## Poses (4 por nível; arquivo `char_colecionadora_<nivel>_<pose>.webp`)
| Pose | Descrição | Animação cíclica (2 a 4 s, procedural no app) |
|---|---|---|
| `apresentacao` | one hand on her hip, the other elegantly extended in welcome, charming smile | respiração/flutuação suave + brilho |
| `vencedor` | chin raised, one arm lifted in a queenly wave, delighted laugh | saltinho e confete |
| `perdedor` | hand on her chest, eyes closed, theatrical offended sigh | cabeça balançando devagar, gota/nuvem |
| `pensador` | one gloved finger touching her cheek, serene evaluating look | respiração lenta e pontos de pensamento |

## Prompt-base (inglês, para o gerador de imagens)
> Semi-realistic 3D robot character, a mature elegant female robot, full-figured with a regal posture, deep ruby red metallic skin, silver hair in a high bun, large gold earrings, a black-and-cream shawl over a high-collared dark dress, cream gloves with gold seams. Golden round headphones, visible robotic seams, confident and fully clothed. Transparent background, studio three-point lighting with warm key light and soft rim light, premium mobile game character, high detail.

Para cada arquivo, acrescente ao prompt-base o nível (ver "Níveis") e a pose (ver "Poses").
