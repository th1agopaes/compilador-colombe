# Compilador Colombe

[![CI](https://github.com/th1agopaes/compilador-colombe/actions/workflows/ci.yml/badge.svg)](https://github.com/th1agopaes/compilador-colombe/actions/workflows/ci.yml)
![Java](https://img.shields.io/badge/Java-21%2B-orange)
![Maven](https://img.shields.io/badge/build-Maven-blue)

Compilador da **Colombe** (`.cb`), uma linguagem de programação procedural em português,
com módulos, registros, vetores e matrizes. Projeto da disciplina de **Compiladores** de
Engenharia da Computação no IFMT, Campus Cuiabá Octayde Jorge da Silva.

```
programa Ola
inicio
	var nome: cadeia
	leia(nome)
	escreve("Olá, ", nome, "!\n")
fim
```

## Fases do compilador

| Fase | Status | Versão |
|---|---|---|
| Especificação formal (EBNF) | ✅ concluída | — |
| Analisador léxico | ✅ concluído | `v0.1.0` |
| Analisador sintático | ✅ concluído | `v0.2.0` |
| Analisador semântico | ✅ concluído | `v0.3.0` |
| **Geração de código** | ✅ concluída | `v1.0.0` |

## Analisador léxico

O analisador léxico lê o código-fonte caractere por caractere e o agrupa em **tokens**,
como um caixa de supermercado que passa os produtos um a um e identifica cada um pelo
código de barras.

- Implementa a [gramática léxica da Colombe](docs/especificacao-lexica.md).
- Usa a regra do **maior casamento**: `a--b` vira `a`, `--`, `b`.
- Informa **linha e coluna** de cada token.
- **Não para no primeiro erro.** Lista todos os erros do arquivo, com dicas para quem vem
  de C/Java (por exemplo: "a Colombe não usa ';'").
- Aceita arquivos do Windows (`\r\n`, BOM, ANSI) e do Linux.

| Token | Exemplos |
|---|---|
| `PALAVRA_RESERVADA` | `programa` `inicio` `se` `enquanto` `e` `ou` `nao` `div` `verdadeiro` |
| `IDENTIFICADOR` | `soma` `Aluno` `_x1` |
| `LITERAL_INTEIRO` / `LITERAL_REAL` | `42` / `3.14` |
| `LITERAL_CARACTERE` / `LITERAL_CADEIA` | `'a'` `'\n'` / `"Ana\n"` |
| `OPERADOR` | `++ -- == != <= >= + - * / ^ < > =` |
| `DELIMITADOR` | `( ) [ ] , : .` |
| `NL` | quebra de linha (terminador de instrução) |
| `ERRO` | trecho inválido (detalhado no fim da saída) |

## Como executar

**Requisitos:** JDK 21 ou superior. O Maven vem pelo wrapper (`./mvnw`); no Windows, use `mvnw.cmd`.

```bash
# 1. Compilar, rodar os testes e gerar target/colombe.jar
./mvnw package

# 2. Analisar um arquivo informado na linha de comando
java -jar target/colombe.jar exemplos/registro-alunos.cb

# 3. Ou rodar sem argumento: o programa pergunta o nome do arquivo
java -jar target/colombe.jar
```

Código de saída: `0` sem erros, `1` com erros léxicos, `2` erro de uso ou de arquivo, `3` erro sintático, `4` erros semânticos, `5` erro de geração.

### Exemplo de saída

```
==============================================================
 Compilador Colombe
 Arquivo: exemplos/registro-alunos.cb
==============================================================
 LIN:COL   TOKEN
   1:1     <PALAVRA_RESERVADA, "programa">
   1:10    <IDENTIFICADOR, "RegistroAlunos">
   1:24    <NL, "\n">
   3:1     <PALAVRA_RESERVADA, "const">
   3:7     <IDENTIFICADOR, "MAX_ALUNOS">
   ...
--------------------------------------------------------------
 Resumo: 485 tokens
   PALAVRA_RESERVADA     70
   IDENTIFICADOR        102
   ...
 --------------------------------------------------------------
 Análise léxica concluída sem erros.
 Análise sintática concluída sem erros.
 Análise semântica concluída sem erros.
```

Com erros (`exemplos/erros-lexicos.cb`):

```
 13 erro(s) léxico(s) encontrado(s):
   Erro léxico [linha 5, coluna 6]: identificador 'média' tem caractere não permitido (use só letras sem acento, dígitos e '_')
   Erro léxico [linha 7, coluna 17]: caractere inválido ';' (a Colombe não usa ';': a instrução termina na quebra de linha)
   Erro léxico [linha 17, coluna 10]: cadeia não terminada: falta o " de fechamento antes do fim da linha
   ...
```

## Analisador sintático

Se o léxico separa as palavras, o sintático confere se elas formam frases bem construídas,
como um corretor gramatical. Ele recebe a lista de tokens e verifica se o programa segue
a gramática da Colombe. Se o programa está correto, devolve a **árvore sintática abstrata (AST)**, que o semântico percorre.

- Técnica **descendente recursiva preditiva (LL(1))**: cada regra da EBNF vira um método
  `parseXxx()`, e um único token à frente basta para decidir o caminho, sem voltar atrás.
- **Precedência e associatividade vêm da própria gramática**: um método por nível (8 níveis),
  `^` associa à direita e relacionais não se encadeiam (`a < b < c` é erro).
- **Para no primeiro erro**, dizendo o que era esperado, com linha e coluna.
- Só roda se o léxico terminou sem erros, para não gerar erros em cascata.

```
 Análise léxica concluída sem erros.
 Análise sintática concluída sem erros.
```

Com erro (`exemplos/erro-sintatico.cb`, um `se` sem `fimse`):

```
 Análise léxica concluída sem erros.
 Erro sintático [linha 7, coluna 1]: esperado 'fimse', encontrado 'fim'
```

## Analisador semântico

O sintático garante que a frase está bem construída; o semântico confere se ela faz sentido.
"O tijolo bebeu a sinfonia" é gramaticalmente correta, mas não faz sentido.

- Percorre a **AST** em uma única passada, na ordem do texto: um nome só existe depois de declarado.
- **Tabela de símbolos com escopos** (pilha de mapas): global, bloco principal e um escopo por módulo.
- **Verificação de tipos**: cada expressão recebe um tipo, calculado de baixo para cima na árvore.
  `int` pode ir para `real` (promoção); o contrário é erro. `/` sempre dá `real`; `div` e `mod` só com `int`.
- **Módulos**: quantidade e tipo dos argumentos; argumento de `ref` precisa ser variável, do mesmo tipo;
  `retorna` com o tipo certo; módulo `vazio` não pode ser usado como valor.
- **Não para no primeiro erro** e evita erros em cascata: o que já deu erro recebe o tipo `ERRO`
  e não gera mensagens novas.
- **Avisos** (não impedem a compilação): variável ou constante nunca usada, módulo nunca chamado.

Com erros (`exemplos/erros-semanticos.cb`):

```
 Aviso semântico [linha 22, coluna 8]: o módulo 'semRetorno' nunca é chamado
 11 erro(s) semântico(s) encontrado(s):
   Erro semântico [linha 22, coluna 8]: o módulo 'semRetorno' devolve int, mas não tem retorna
   Erro semântico [linha 30, coluna 2]: tipo incompatível: 'nome' é cadeia e o valor é int
   Erro semântico [linha 33, coluna 9]: o parâmetro 'x' é ref: o argumento precisa ser uma variável
   Erro semântico [linha 35, coluna 6]: o módulo 'dobrar' é vazio e não devolve valor
   ...
```

## Gerador de código

Com o programa aprovado pelo semântico, o gerador percorre a AST e escreve um programa
**Python 3** equivalente, mostrado no console e salvo ao lado do fonte (`prog.cb` → `prog.py`).

- Usa o tipo de cada expressão calculado pelo semântico (AST decorada).
- `registro` vira `class`; vetor e matriz viram listas; cópias com `copy.deepcopy`.
- `ref` de vetor/registro passa o objeto; `ref` de `int`/`real`... volta no `return` (valor-resultado).
- Parênteses só onde a precedência do Python exige (`-2^2` → `(-2) ** 2`).

## Programas de exemplo

| Arquivo | Conteúdo |
|---|---|
| [`registro-alunos.cb`](exemplos/registro-alunos.cb) | programa exemplo da linguagem: registros, vetor de registros, módulos com parâmetro por valor e por referência |
| [`todos-os-tokens.cb`](exemplos/todos-os-tokens.cb) | usa todas as categorias de token (sem erros) |
| [`erros-lexicos.cb`](exemplos/erros-lexicos.cb) | um erro léxico proposital por linha |
| [`erro-sintatico.cb`](exemplos/erro-sintatico.cb) | um `se` sem `fimse` (erro sintático proposital) |
| [`erros-semanticos.cb`](exemplos/erros-semanticos.cb) | um erro semântico proposital por linha marcada (tipos, constantes, módulos) |

## Estrutura do projeto

```
src/main/java/ec/comp/
├── App.java                      # linha de comando: léxico -> sintático -> semântico -> gerador
├── analisador/
│   ├── AnalisadorLexico.java     # o scanner: nextToken()
│   ├── AnalisadorSintatico.java  # o parser: um método parseXxx() por regra da EBNF; devolve a AST
│   ├── AnalisadorSemantico.java  # percorre a AST: escopos, tipos, módulos e avisos
│   └── PalavrasReservadas.java   # as 40 palavras reservadas (Set, busca O(1))
├── ast/                          # nós da árvore (records + sealed interfaces)
│   ├── Programa.java, Bloco.java, Posicao.java
│   └── Declaracao.java, Comando.java, Expressao.java, TipoDeclarado.java
├── gerador/
│   ├── GeradorPython.java        # percorre a AST e escreve o Python 3
│   └── ErroGeracao.java          # o que o gerador não traduz (saída 5)
├── semantico/
│   ├── Tipo.java                 # tipos conferidos: primitivos, vetor, matriz, registro, ERRO
│   ├── Simbolo.java              # o que a tabela guarda para cada nome
│   ├── TabelaDeSimbolos.java     # pilha de escopos
│   └── ErroSemantico.java, AvisoSemantico.java
├── model/
│   ├── TipoToken.java            # categorias de token
│   ├── Token.java                # tipo + lexema + linha + coluna (imutável)
│   ├── ErroLexico.java           # mensagem + linha + coluna
│   └── ErroSintatico.java        # exceção: mensagem + linha + coluna
└── util/AlphaNumericoUtil.java   # classificação de caracteres
src/test/java/ec/comp/            # testes JUnit (unitários + exemplos + linha de comando)
exemplos/                         # programas .cb
docs/                             # especificação léxica (EBNF)
```

## Testes

```bash
./mvnw test
```

São 101 testes, que cobrem o léxico (maior casamento, escapes, `\r\n`, recuperação de erros),
o sintático (os 8 níveis de precedência, a forma da AST e mensagens de erro com linha e coluna),
o semântico (escopos, tipos, seletores, constantes, chamadas, `ref`, `retorna` e avisos),
os programas de exemplo e a linha de comando.
O [GitHub Actions](.github/workflows/ci.yml) roda todos a cada push, no Java 21 e no 25.

## Autor

**Thiago Paes** ([@th1agopaes](https://github.com/th1agopaes)), Engenharia da Computação, IFMT.
Disciplina de Compiladores, prof. Evandro César Freiberger.
