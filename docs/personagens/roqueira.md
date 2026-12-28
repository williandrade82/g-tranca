# Ficha de arte: Roqueira (`ROQUEIRA`)

Robô **Faísca** — "Pisquei, bati!" Regras e níveis em `definition.md` §14.5.
Convenções de arquivo, formato e checklist: [README.md](README.md).

## Descrição visual (vale para os 3 níveis)
- Adulta, corpo atlético e compacto, elétrica e impaciente.
- Moicano vermelho com base grafite, raio vermelho pintado no rosto.
- Jaqueta preta com rebites (obrigatória em todas as poses); fones dourados.
- **Cor dominante da pele:** amarelo (~44-56° de matiz).

## Estilo de jogo (preferências; não mudam regra)
Velocista: quer mão curta. Prefere o monte ao lixo para não encher a mão, usa o coringa sem dó, corre para o morto e bate assim que pode. Ponto fraco: faz poucos pontos por partida.

Intenção dos ajustes no `:ai` (`PlayStyle.VELOCISTA`): bem menos lixo, pouco cuidado com o coringa, muita pressa de baixar e de bater.

## Nomes (reserva para os jogadores online; não são sorteados para os robôs)
Rita, Bárbara, Carla, Débora, Janaína, Paula, Renata, Vanessa, Viviane, Tatiana

## Níveis (mesmo desenho-base, sinais de experiência crescentes)
- Iniciante: jaqueta simples; 1 estrela.
- Maduro: jaqueta com emblemas e pulseiras de rebites; 2 estrelas.
- Sênior: jaqueta com ombreiras douradas, corrente com coroa; 3 estrelas.

## Poses (4 por nível; arquivo `char_roqueira_<nivel>_<pose>.webp`)
| Pose | Descrição | Animação cíclica (2 a 4 s, procedural no app) |
|---|---|---|
| `apresentacao` | pointing at the viewer with one hand, other hand holding her jacket, daring grin | respiração/flutuação suave + brilho |
| `vencedor` | air-guitar pose, head thrown back, shouting with joy | saltinho e confete |
| `perdedor` | arms crossed, sulky pout looking away | cabeça balançando devagar, gota/nuvem |
| `pensador` | biting her lip, one hand against her chin, impatient intense stare | respiração lenta e pontos de pensamento |

## Prompt-base (inglês, para o gerador de imagens)
> Semi-realistic 3D robot character, an adult female robot rocker, compact athletic build, electric yellow metallic skin, graphite and red mohawk, a red lightning bolt painted across one eye, a black studded leather jacket over a dark t-shirt. Golden round headphones, visible robotic seams, confident and fully clothed. Transparent background, studio three-point lighting with warm key light and soft rim light, premium mobile game character, high detail.

Para cada arquivo, acrescente ao prompt-base o nível (ver "Níveis") e a pose (ver "Poses").
