# Ficha de arte: Misteriosa (`MISTERIOSA`)

Robô **Luna** — "Você só vê o que eu quero mostrar..." Regras e níveis em `definition.md` §14.5.
Convenções de arquivo, formato e checklist: [README.md](README.md).

## Descrição visual (vale para os 3 níveis)
- Sem idade definida, alta e esguia, calma e enigmática.
- Cabelo longo azul-noite; pontos de luz como estrelas no rosto.
- Capa com capuz e pingente de lua (obrigatórios em todas as poses); fones dourados e broche de coroa.
- **Cor dominante da pele:** turquesa (~165-185° de matiz).

## Estilo de jogo (preferências; não mudam regra)
Dissimulada: baixa pouco e tarde, faz descartes difíceis de ler e, com a mão pronta, abre muita coisa de uma vez. Ponto fraco: se alguém bate antes, fica com muitas cartas na mão.

Intenção dos ajustes no `:ai` (`PlayStyle.DISSIMULADO`): bem menos pressa de baixar, um pouco mais de cuidado com o coringa e sorteio entre descartes parecidos.

## Nomes (reserva para os jogadores online; não são sorteados para os robôs)
Yara, Aurora, Flora, Jade, Stella, Celeste, Selena, Ísis, Pérola, Maya

## Níveis (mesmo desenho-base, sinais de experiência crescentes)
- Iniciante: capa lisa, lua prateada; 1 estrela.
- Maduro: capa com constelações, lua maior; 2 estrelas.
- Sênior: capa com bordas douradas, lua de ouro, diadema; 3 estrelas.

## Poses (4 por nível; arquivo `char_misteriosa_<nivel>_<pose>.webp`)
| Pose | Descrição | Animação cíclica (2 a 4 s, procedural no app) |
|---|---|---|
| `apresentacao` | one finger over her lips in a secret gesture, subtle knowing smile, other hand holding the cape | respiração/flutuação suave + brilho |
| `vencedor` | cape opened wide with both arms, radiant smile | saltinho e confete |
| `perdedor` | hood pulled over her eyes, head lowered, quiet disappointed look | cabeça balançando devagar, gota/nuvem |
| `pensador` | fingertips touching each other, eyes looking up to the side, calm expression | respiração lenta e pontos de pensamento |

## Prompt-base (inglês, para o gerador de imagens)
> Semi-realistic 3D robot character, an enigmatic ageless female robot, tall and slender, turquoise metallic skin with tiny star-like points of light, long midnight-blue hair, a dark indigo hooded cape, a crescent moon pendant. Golden round headphones, visible robotic seams, confident and fully clothed. Transparent background, studio three-point lighting with warm key light and soft rim light, premium mobile game character, high detail.

Para cada arquivo, acrescente ao prompt-base o nível (ver "Níveis") e a pose (ver "Poses").
