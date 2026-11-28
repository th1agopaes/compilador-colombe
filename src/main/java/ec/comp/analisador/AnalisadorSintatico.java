package ec.comp.analisador;

import java.util.ArrayList;
import java.util.List;

import ec.comp.ast.Bloco;
import ec.comp.ast.Comando;
import ec.comp.ast.Declaracao;
import ec.comp.ast.Expressao;
import ec.comp.ast.Posicao;
import ec.comp.ast.Programa;
import ec.comp.ast.TipoDeclarado;
import ec.comp.model.ErroSintatico;
import ec.comp.model.TipoToken;
import ec.comp.model.Token;

/**
 * Analisador sintático (parser) da linguagem Colombe.
 *
 * Técnica: descendente recursivo preditivo. Cada regra (não-terminal) da EBNF
 * vira um método parseXxx(), que lê a regra da esquerda para a direita:
 *   - terminal            -> consumir(...)
 *   - { ... } (repetição) -> while
 *   - [ ... ] (opcional)  -> if
 *   - a | b (alternativa) -> if / else, decidido pelo token atual (lookahead)
 *
 * A gramática da Colombe é LL(1): olhar UM token à frente sempre basta para
 * escolher a regra, então o parser nunca precisa voltar atrás (backtracking).
 *
 * No primeiro erro, lança ErroSintatico com a linha e a coluna do token.
 * Cada método devolve o nó da AST (pacote ec.comp.ast) da sua regra;
 * parsePrograma() devolve a raiz, que o analisador semântico percorre.
 */
public class AnalisadorSintatico {

    private static final String[] TIPOS_PRIMITIVOS = {"int", "real", "logico", "caractere", "cadeia"};
    /** Palavras reservadas que podem começar um comando (parte do FIRST(comando)) */
    private static final String[] PALAVRAS_DE_COMANDO = {"se", "enquanto", "repita", "para", "leia", "escreve", "retorna"};
    private final List<Token> tokens;
    private int pos = 0;

    public AnalisadorSintatico(List<Token> tokens) {
        this.tokens = tokens;
    }

    // =====================================================================
    //  Regras da gramática
    // =====================================================================

        /**
     * programa = [ NL ] , "programa" , identificador , NL ,
     *            { declaracao_global } ,
     *            "inicio" , NL , bloco , "fim" , [ NL ] ;
     *
     * Devolve a raiz da AST, que o analisador semântico vai percorrer.
     */
    public Programa parsePrograma() {
        if (verificar(TipoToken.NL)) {          // [ NL ]
            consumir(TipoToken.NL);
        }
        consumir(TipoToken.PALAVRA_RESERVADA, "programa");
        Token nome = consumir(TipoToken.IDENTIFICADOR);
        consumir(TipoToken.NL);
        List<Declaracao> globais = parseDeclaracoesGlobais();   // { declaracao_global }
        consumir(TipoToken.PALAVRA_RESERVADA, "inicio");
        consumir(TipoToken.NL);
        Bloco principal = parseBloco();
        consumir(TipoToken.PALAVRA_RESERVADA, "fim");
        if (verificar(TipoToken.NL)) {          // [ NL ]
            consumir(TipoToken.NL);
        }
        consumir(TipoToken.FIM);                // nada depois do "fim"
        return new Programa(Posicao.de(nome), nome.getToken(), globais, principal);
    }

    /**
     * { declaracao_global }
     * Repete enquanto o token atual puder COMEÇAR uma declaração global.
     */
    private List<Declaracao> parseDeclaracoesGlobais() {
        List<Declaracao> globais = new ArrayList<>();
        while (verificar(TipoToken.PALAVRA_RESERVADA, "const", "var", "registro", "modulo")) {
            globais.add(parseDeclaracaoGlobal());
        }
        return globais;
    }

    /** declaracao_global = declaracao_constante | declaracao_variavel | declaracao_registro | declaracao_modulo ; */
    private Declaracao parseDeclaracaoGlobal() {
        return switch (tokenAtual().getToken()) {
            case "const" -> parseDeclaracaoConstante();
            case "var" -> parseDeclaracaoVariavel();
            case "registro" -> parseDeclaracaoRegistro();
            default -> parseDeclaracaoModulo();   // o while já garantiu que é "modulo"
        };
    }

    /** bloco = { declaracao_variavel } , { comando } ; */
    private Bloco parseBloco() {
        List<Declaracao.Variavel> variaveis = new ArrayList<>();
        while (verificar(TipoToken.PALAVRA_RESERVADA, "var")) {
            variaveis.add(parseDeclaracaoVariavel());
        }
        return new Bloco(variaveis, parseComandos());
    }

    // ---------- declarações de dados ----------

    /** declaracao_constante = "const" , identificador , ":" , tipo_primitivo , "=" , expressao , NL ; */
    private Declaracao.Constante parseDeclaracaoConstante() {
        consumir(TipoToken.PALAVRA_RESERVADA, "const");
        Token nome = consumir(TipoToken.IDENTIFICADOR);
        consumir(TipoToken.DELIMITADOR, ":");
        TipoDeclarado tipo = parseTipoPrimitivo();
        consumir(TipoToken.OPERADOR, "=");
        Expressao valor = parseExpressao();
        consumir(TipoToken.NL);
        return new Declaracao.Constante(Posicao.de(nome), nome.getToken(), tipo, valor);
    }

    /** declaracao_variavel = "var" , identificador , ":" , tipo , [ "=" , expressao ] , NL ; */
    private Declaracao.Variavel parseDeclaracaoVariavel() {
        consumir(TipoToken.PALAVRA_RESERVADA, "var");
        Token nome = consumir(TipoToken.IDENTIFICADOR);
        consumir(TipoToken.DELIMITADOR, ":");
        TipoDeclarado tipo = parseTipo();
        Expressao valorInicial = null;
        if (verificar(TipoToken.OPERADOR, "=")) {   // [ "=" , expressao ]
            consumir(TipoToken.OPERADOR, "=");
            valorInicial = parseExpressao();
        }
        consumir(TipoToken.NL);
        return new Declaracao.Variavel(Posicao.de(nome), nome.getToken(), tipo, valorInicial);
    }

    /** declaracao_registro = "registro" , identificador , NL , campo , { campo } , "fim" , NL ; */
    private Declaracao.Registro parseDeclaracaoRegistro() {
        consumir(TipoToken.PALAVRA_RESERVADA, "registro");
        Token nome = consumir(TipoToken.IDENTIFICADOR);
        consumir(TipoToken.NL);
        List<Declaracao.Campo> campos = new ArrayList<>();
        campos.add(parseCampo());                   // campo   (pelo menos um)
        while (verificar(TipoToken.IDENTIFICADOR)) {
            campos.add(parseCampo());               // { campo }
        }
        consumir(TipoToken.PALAVRA_RESERVADA, "fim");
        consumir(TipoToken.NL);
        return new Declaracao.Registro(Posicao.de(nome), nome.getToken(), campos);
    }

    /** campo = identificador , ":" , tipo , NL ; */
    private Declaracao.Campo parseCampo() {
        Token nome = consumir(TipoToken.IDENTIFICADOR);
        consumir(TipoToken.DELIMITADOR, ":");
        TipoDeclarado tipo = parseTipo();
        consumir(TipoToken.NL);
        return new Declaracao.Campo(Posicao.de(nome), nome.getToken(), tipo);
    }

    // ---------- tipos ----------

    /** tipo = tipo_base | tipo_vetor | tipo_matriz ; */
    private TipoDeclarado parseTipo() {
        if (verificar(TipoToken.PALAVRA_RESERVADA, "vetor")) {
            return parseTipoVetor();
        } else if (verificar(TipoToken.PALAVRA_RESERVADA, "matriz")) {
            return parseTipoMatriz();
        } else {
            return parseTipoBase();
        }
    }

    /** tipo_base = tipo_primitivo | identificador ; (identificador = nome de registro) */
    private TipoDeclarado parseTipoBase() {
        if (verificar(TipoToken.PALAVRA_RESERVADA, TIPOS_PRIMITIVOS)) {
            Token tipo = avancar();
            return new TipoDeclarado.Primitivo(Posicao.de(tipo), tipo.getToken());
        } else if (verificar(TipoToken.IDENTIFICADOR)) {
            Token nome = avancar();
            return new TipoDeclarado.Registro(Posicao.de(nome), nome.getToken());
        } else {
            throw erro("um tipo (primitivo ou nome de registro)");
        }
    }

    /** tipo_primitivo = "int" | "real" | "logico" | "caractere" | "cadeia" ; */
    private TipoDeclarado parseTipoPrimitivo() {
        if (!verificar(TipoToken.PALAVRA_RESERVADA, TIPOS_PRIMITIVOS)) {
            throw erro("um tipo primitivo");
        }
        Token tipo = avancar();
        return new TipoDeclarado.Primitivo(Posicao.de(tipo), tipo.getToken());
    }

    /** tipo_vetor = "vetor" , "[" , tamanho , "]" , "de" , tipo_base ; */
    private TipoDeclarado parseTipoVetor() {
        Token vetor = consumir(TipoToken.PALAVRA_RESERVADA, "vetor");
        consumir(TipoToken.DELIMITADOR, "[");
        TipoDeclarado.Tamanho tamanho = parseTamanho();
        consumir(TipoToken.DELIMITADOR, "]");
        consumir(TipoToken.PALAVRA_RESERVADA, "de");
        return new TipoDeclarado.Vetor(Posicao.de(vetor), tamanho, parseTipoBase());
    }

    /** tipo_matriz = "matriz" , "[" , tamanho , "]" , "[" , tamanho , "]" , "de" , tipo_base ; */
    private TipoDeclarado parseTipoMatriz() {
        Token matriz = consumir(TipoToken.PALAVRA_RESERVADA, "matriz");
        consumir(TipoToken.DELIMITADOR, "[");
        TipoDeclarado.Tamanho linhas = parseTamanho();
        consumir(TipoToken.DELIMITADOR, "]");
        consumir(TipoToken.DELIMITADOR, "[");
        TipoDeclarado.Tamanho colunas = parseTamanho();
        consumir(TipoToken.DELIMITADOR, "]");
        consumir(TipoToken.PALAVRA_RESERVADA, "de");
        return new TipoDeclarado.Matriz(Posicao.de(matriz), linhas, colunas, parseTipoBase());
    }

    /** tamanho = literal_inteiro | identificador ; (identificador = constante inteira) */
    private TipoDeclarado.Tamanho parseTamanho() {
        if (verificar(TipoToken.LITERAL_INTEIRO) || verificar(TipoToken.IDENTIFICADOR)) {
            Token tamanho = avancar();
            boolean literal = tamanho.getTipoToken() == TipoToken.LITERAL_INTEIRO;
            return new TipoDeclarado.Tamanho(Posicao.de(tamanho), tamanho.getToken(), literal);
        } else {
            throw erro("um tamanho (inteiro ou constante)");
        }
    }

    /** tipo_retorno = tipo | "vazio" ; */
    private TipoDeclarado parseTipoRetorno() {
        if (verificar(TipoToken.PALAVRA_RESERVADA, "vazio")) {
            Token vazio = avancar();
            return new TipoDeclarado.Primitivo(Posicao.de(vazio), vazio.getToken());
        } else {
            return parseTipo();
        }
    }

    // ---------- módulos ----------

    /**
     * declaracao_modulo = "modulo" , identificador , "(" , [ lista_parametros ] , ")" ,
     *                     ":" , tipo_retorno , NL , bloco , "fim" , NL ;
     */
    private Declaracao.Modulo parseDeclaracaoModulo() {
        consumir(TipoToken.PALAVRA_RESERVADA, "modulo");
        Token nome = consumir(TipoToken.IDENTIFICADOR);
        consumir(TipoToken.DELIMITADOR, "(");
        List<Declaracao.Parametro> parametros = verificar(TipoToken.DELIMITADOR, ")")
                ? List.of()                             // [ lista_parametros ] ausente
                : parseListaParametros();
        consumir(TipoToken.DELIMITADOR, ")");
        consumir(TipoToken.DELIMITADOR, ":");
        TipoDeclarado retorno = parseTipoRetorno();
        consumir(TipoToken.NL);
        Bloco corpo = parseBloco();                     // o mesmo bloco do inicio...fim
        consumir(TipoToken.PALAVRA_RESERVADA, "fim");
        consumir(TipoToken.NL);
        return new Declaracao.Modulo(Posicao.de(nome), nome.getToken(), parametros, retorno, corpo);
    }

    /** lista_parametros = parametro , { "," , parametro } ; */
    private List<Declaracao.Parametro> parseListaParametros() {
        List<Declaracao.Parametro> parametros = new ArrayList<>();
        parametros.add(parseParametro());
        while (verificar(TipoToken.DELIMITADOR, ",")) {
            avancar();
            parametros.add(parseParametro());
        }
        return parametros;
    }

    /** parametro = [ "ref" ] , identificador , ":" , tipo ; */
    private Declaracao.Parametro parseParametro() {
        boolean ref = verificar(TipoToken.PALAVRA_RESERVADA, "ref");   // [ "ref" ] -> por referência
        if (ref) {
            avancar();
        }
        Token nome = consumir(TipoToken.IDENTIFICADOR);
        consumir(TipoToken.DELIMITADOR, ":");
        return new Declaracao.Parametro(Posicao.de(nome), ref, nome.getToken(), parseTipo());
    }

    // ---------- comandos ----------

    /** { comando } -- repete enquanto o token atual puder COMEÇAR um comando */
    private List<Comando> parseComandos() {
        List<Comando> comandos = new ArrayList<>();
        while (podeIniciarComando()) {
            comandos.add(parseComando());
        }
        return comandos;
    }

    /** FIRST(comando) = { identificador, "++", "--", se, enquanto, repita, para, leia, escreve, retorna } */
    private boolean podeIniciarComando() {
        return verificar(TipoToken.IDENTIFICADOR)
                || verificar(TipoToken.OPERADOR, "++", "--")
                || verificar(TipoToken.PALAVRA_RESERVADA, PALAVRAS_DE_COMANDO);
    }

    /**
     * comando = ( comando_identificador | comando_incremento | comando_se
     *         | comando_enquanto | comando_repita | comando_para
     *         | comando_leia | comando_escreve | comando_retorna ) , NL ;
     */
    private Comando parseComando() {
        Comando comando;
        if (verificar(TipoToken.IDENTIFICADOR)) {
            comando = parseComandoIdentificador();
        } else if (verificar(TipoToken.OPERADOR, "++", "--")) {
            comando = parseComandoIncremento();
        } else {
            comando = switch (tokenAtual().getToken()) {
                case "leia" -> parseComandoLeia();
                case "escreve" -> parseComandoEscreve();
                case "retorna" -> parseComandoRetorna();
                case "se" -> parseComandoSe();
                case "enquanto" -> parseComandoEnquanto();
                case "repita" -> parseComandoRepita();
                case "para" -> parseComandoPara();
                default -> throw erro("um comando");
            };
        }
        consumir(TipoToken.NL);     // todo comando termina na quebra de linha
        return comando;
    }

    /**
     * comando_identificador = identificador ,
     *       ( "(" , [ lista_argumentos ] , ")"
     *       | { seletor } , ( "=" , expressao | "++" | "--" ) ) ;
     */
    private Comando parseComandoIdentificador() {
        Token nome = consumir(TipoToken.IDENTIFICADOR);
        if (verificar(TipoToken.DELIMITADOR, "(")) {           // chamada: somar(a, b)
            Expressao.Chamada chamada =
                    new Expressao.Chamada(Posicao.de(nome), nome.getToken(), parseArgumentos());
            return new Comando.Chamada(chamada.pos(), chamada);
        }
        Expressao.Variavel alvo =                               // turma[i].nome
                new Expressao.Variavel(Posicao.de(nome), nome.getToken(), parseSeletores());
        if (verificar(TipoToken.OPERADOR, "=")) {               // atribuição
            avancar();
            return new Comando.Atribuicao(alvo.pos(), alvo, parseExpressao());
        } else if (verificar(TipoToken.OPERADOR, "++", "--")) { // i++ / i--
            Token op = avancar();
            return new Comando.Incremento(alvo.pos(), op.getToken(), alvo);
        } else {
            throw erro("'=', '++' ou '--'");
        }
    }

    /** comando_incremento = ( "++" | "--" ) , variavel ; */
    private Comando parseComandoIncremento() {
        Token op = avancar();                      // "++" ou "--" (já verificado)
        return new Comando.Incremento(Posicao.de(op), op.getToken(), parseVariavel());
    }

    /** comando_leia = "leia" , "(" , variavel , ")" ; */
    private Comando parseComandoLeia() {
        Token leia = consumir(TipoToken.PALAVRA_RESERVADA, "leia");
        consumir(TipoToken.DELIMITADOR, "(");
        Expressao.Variavel alvo = parseVariavel();
        consumir(TipoToken.DELIMITADOR, ")");
        return new Comando.Leia(Posicao.de(leia), alvo);
    }

    /** comando_escreve = "escreve" , "(" , expressao , { "," , expressao } , ")" ; */
    private Comando parseComandoEscreve() {
        Token escreve = consumir(TipoToken.PALAVRA_RESERVADA, "escreve");
        consumir(TipoToken.DELIMITADOR, "(");
        List<Expressao> valores = parseListaArgumentos();   // mesma forma: expressao , { "," , expressao }
        consumir(TipoToken.DELIMITADOR, ")");
        return new Comando.Escreve(Posicao.de(escreve), valores);
    }

    /** comando_retorna = "retorna" , expressao ; */
    private Comando parseComandoRetorna() {
        Token retorna = consumir(TipoToken.PALAVRA_RESERVADA, "retorna");
        return new Comando.Retorna(Posicao.de(retorna), parseExpressao());
    }

    /** comando_se = "se" , expressao , "entao" , NL , { comando } , [ "senao" , NL , { comando } ] , "fimse" ; */
    private Comando parseComandoSe() {
        Token se = consumir(TipoToken.PALAVRA_RESERVADA, "se");
        Expressao condicao = parseExpressao();
        consumir(TipoToken.PALAVRA_RESERVADA, "entao");
        consumir(TipoToken.NL);
        List<Comando> entao = parseComandos();
        List<Comando> senao = List.of();
        if (verificar(TipoToken.PALAVRA_RESERVADA, "senao")) {   // [ senao ... ]
            avancar();
            consumir(TipoToken.NL);
            senao = parseComandos();
        }
        consumir(TipoToken.PALAVRA_RESERVADA, "fimse");
        return new Comando.Se(Posicao.de(se), condicao, entao, senao);
    }

    /** comando_enquanto = "enquanto" , expressao , "faca" , NL , { comando } , "fimenquanto" ; */
    private Comando parseComandoEnquanto() {
        Token enquanto = consumir(TipoToken.PALAVRA_RESERVADA, "enquanto");
        Expressao condicao = parseExpressao();
        consumir(TipoToken.PALAVRA_RESERVADA, "faca");
        consumir(TipoToken.NL);
        List<Comando> corpo = parseComandos();
        consumir(TipoToken.PALAVRA_RESERVADA, "fimenquanto");
        return new Comando.Enquanto(Posicao.de(enquanto), condicao, corpo);
    }

    /** comando_repita = "repita" , NL , { comando } , "ate" , expressao ; */
    private Comando parseComandoRepita() {
        Token repita = consumir(TipoToken.PALAVRA_RESERVADA, "repita");
        consumir(TipoToken.NL);
        List<Comando> corpo = parseComandos();
        consumir(TipoToken.PALAVRA_RESERVADA, "ate");
        return new Comando.Repita(Posicao.de(repita), corpo, parseExpressao());
    }

    /**
     * comando_para = "para" , identificador , "de" , expressao , "ate" , expressao ,
     *                [ "passo" , expressao ] , "faca" , NL , { comando } , "fimpara" ;
     */
    private Comando parseComandoPara() {
        Token para = consumir(TipoToken.PALAVRA_RESERVADA, "para");
        Token nome = consumir(TipoToken.IDENTIFICADOR);
        Expressao.Variavel controle = new Expressao.Variavel(Posicao.de(nome), nome.getToken(), List.of());
        consumir(TipoToken.PALAVRA_RESERVADA, "de");
        Expressao de = parseExpressao();
        consumir(TipoToken.PALAVRA_RESERVADA, "ate");
        Expressao ate = parseExpressao();
        Expressao passo = null;
        if (verificar(TipoToken.PALAVRA_RESERVADA, "passo")) {   // [ passo ... ]
            avancar();
            passo = parseExpressao();
        }
        consumir(TipoToken.PALAVRA_RESERVADA, "faca");
        consumir(TipoToken.NL);
        List<Comando> corpo = parseComandos();
        consumir(TipoToken.PALAVRA_RESERVADA, "fimpara");
        return new Comando.Para(Posicao.de(para), controle, de, ate, passo, corpo);
    }

    // ---------- variáveis e chamadas ----------

    /** variavel = identificador , { seletor } ; */
    private Expressao.Variavel parseVariavel() {
        Token nome = consumir(TipoToken.IDENTIFICADOR);
        return new Expressao.Variavel(Posicao.de(nome), nome.getToken(), parseSeletores());
    }

    /** { seletor }  -- repete enquanto vier "[" ou "." */
    private List<Expressao.Seletor> parseSeletores() {
        List<Expressao.Seletor> seletores = new ArrayList<>();
        while (verificar(TipoToken.DELIMITADOR, "[", ".")) {
            seletores.add(parseSeletor());
        }
        return seletores;
    }

    /** seletor = "[" , expressao , "]" | "." , identificador ; */
    private Expressao.Seletor parseSeletor() {
        if (verificar(TipoToken.DELIMITADOR, "[")) {   // índice: v[i]
            Token abre = avancar();
            Expressao indice = parseExpressao();
            consumir(TipoToken.DELIMITADOR, "]");
            return new Expressao.Seletor.Indice(Posicao.de(abre), indice);
        } else {                                        // campo: aluno.nome
            consumir(TipoToken.DELIMITADOR, ".");
            Token campo = consumir(TipoToken.IDENTIFICADOR);
            return new Expressao.Seletor.Campo(Posicao.de(campo), campo.getToken());
        }
    }

    /** "(" , [ lista_argumentos ] , ")"  -- parte da chamada de módulo */
    private List<Expressao> parseArgumentos() {
        consumir(TipoToken.DELIMITADOR, "(");
        List<Expressao> argumentos = verificar(TipoToken.DELIMITADOR, ")")
                ? List.of()                             // [ lista_argumentos ] ausente
                : parseListaArgumentos();
        consumir(TipoToken.DELIMITADOR, ")");
        return argumentos;
    }

    /** lista_argumentos = expressao , { "," , expressao } ; */
    private List<Expressao> parseListaArgumentos() {
        List<Expressao> expressoes = new ArrayList<>();
        expressoes.add(parseExpressao());
        while (verificar(TipoToken.DELIMITADOR, ",")) {
            avancar();
            expressoes.add(parseExpressao());
        }
        return expressoes;
    }

    // ---------- expressões (nível 8 = menor precedência ... nível 1 = maior) ----------
    // Cada laço { op , operando } junta o resultado anterior como filho ESQUERDO:
    // a - b - c vira (a - b) - c, ou seja, associatividade à esquerda.

    /** expressao = expr_e , { ( "ou" | "xou" ) , expr_e } ;   (nível 8) */
    private Expressao parseExpressao() {
        Expressao esquerda = parseExprE();
        while (verificar(TipoToken.PALAVRA_RESERVADA, "ou", "xou")) {
            Token op = avancar();
            esquerda = new Expressao.Binaria(Posicao.de(op), op.getToken(), esquerda, parseExprE());
        }
        return esquerda;
    }

    /** expr_e = expr_igualdade , { "e" , expr_igualdade } ;   (nível 7) */
    private Expressao parseExprE() {
        Expressao esquerda = parseExprIgualdade();
        while (verificar(TipoToken.PALAVRA_RESERVADA, "e")) {
            Token op = avancar();
            esquerda = new Expressao.Binaria(Posicao.de(op), op.getToken(), esquerda, parseExprIgualdade());
        }
        return esquerda;
    }

    /** expr_igualdade = expr_relacional , [ ( "==" | "!=" ) , expr_relacional ] ;   (nível 6) */
    private Expressao parseExprIgualdade() {
        Expressao esquerda = parseExprRelacional();
        if (verificar(TipoToken.OPERADOR, "==", "!=")) {      // [ ] -> if: não encadeia
            Token op = avancar();
            return new Expressao.Binaria(Posicao.de(op), op.getToken(), esquerda, parseExprRelacional());
        }
        return esquerda;
    }

    /** expr_relacional = expr_aditiva , [ ( "<" | ">" | "<=" | ">=" ) , expr_aditiva ] ;   (nível 5) */
    private Expressao parseExprRelacional() {
        Expressao esquerda = parseExprAditiva();
        if (verificar(TipoToken.OPERADOR, "<", ">", "<=", ">=")) {
            Token op = avancar();
            return new Expressao.Binaria(Posicao.de(op), op.getToken(), esquerda, parseExprAditiva());
        }
        return esquerda;
    }

    /** expr_aditiva = expr_multiplicativa , { ( "+" | "-" ) , expr_multiplicativa } ;   (nível 4) */
    private Expressao parseExprAditiva() {
        Expressao esquerda = parseExprMultiplicativa();
        while (verificar(TipoToken.OPERADOR, "+", "-")) {
            Token op = avancar();
            esquerda = new Expressao.Binaria(Posicao.de(op), op.getToken(), esquerda, parseExprMultiplicativa());
        }
        return esquerda;
    }

    /** expr_multiplicativa = expr_potencia , { ( "*" | "/" | "div" | "mod" ) , expr_potencia } ;   (nível 3) */
    private Expressao parseExprMultiplicativa() {
        Expressao esquerda = parseExprPotencia();
        while (verificar(TipoToken.OPERADOR, "*", "/")
                || verificar(TipoToken.PALAVRA_RESERVADA, "div", "mod")) {
            Token op = avancar();
            esquerda = new Expressao.Binaria(Posicao.de(op), op.getToken(), esquerda, parseExprPotencia());
        }
        return esquerda;
    }

    /** expr_potencia = expr_unaria , [ "^" , expr_potencia ] ;   (nível 2) */
    private Expressao parseExprPotencia() {
        Expressao base = parseExprUnaria();
        if (verificar(TipoToken.OPERADOR, "^")) {
            Token op = avancar();
            // chama a si mesma: o resto vira filho DIREITO -> 2^3^2 = 2^(3^2)
            return new Expressao.Binaria(Posicao.de(op), op.getToken(), base, parseExprPotencia());
        }
        return base;
    }

    /**
     * expr_unaria = ( "nao" | "-" ) , expr_unaria
     *             | ( "++" | "--" ) , variavel
     *             | primario ;   (nível 1)
     */
    private Expressao parseExprUnaria() {
        if (verificar(TipoToken.PALAVRA_RESERVADA, "nao") || verificar(TipoToken.OPERADOR, "-")) {
            Token op = avancar();
            return new Expressao.Unaria(Posicao.de(op), op.getToken(), parseExprUnaria());
        } else if (verificar(TipoToken.OPERADOR, "++", "--")) {
            Token op = avancar();
            return new Expressao.Incremento(Posicao.de(op), op.getToken(), true, parseVariavel());
        } else {
            return parsePrimario();
        }
    }

    /**
     * primario = literal
     *          | "(" , expressao , ")"
     *          | identificador , ( "(" , [ lista_argumentos ] , ")"
     *                            | { seletor } , [ "++" | "--" ] ) ;
     */
    private Expressao parsePrimario() {
        if (verificarLiteral()) {
            Token literal = avancar();
            return new Expressao.Literal(Posicao.de(literal), literal.getTipoToken(), literal.getToken());
        } else if (verificar(TipoToken.DELIMITADOR, "(")) {
            avancar();
            Expressao dentro = parseExpressao();
            consumir(TipoToken.DELIMITADOR, ")");
            return dentro;                                   // parênteses não viram nó
        } else if (verificar(TipoToken.IDENTIFICADOR)) {
            Token nome = avancar();
            if (verificar(TipoToken.DELIMITADOR, "(")) {     // chamada: somar(a, b)
                return new Expressao.Chamada(Posicao.de(nome), nome.getToken(), parseArgumentos());
            }
            Expressao.Variavel variavel =                    // variável: turma[i].nome
                    new Expressao.Variavel(Posicao.de(nome), nome.getToken(), parseSeletores());
            if (verificar(TipoToken.OPERADOR, "++", "--")) { // [ "++" | "--" ]
                Token op = avancar();
                return new Expressao.Incremento(Posicao.de(op), op.getToken(), false, variavel);
            }
            return variavel;
        } else {
            throw erro("uma expressão");
        }
    }

    // =====================================================================
    //  Auxiliares
    // =====================================================================

    /** Token da posição atual; se passar do fim, devolve o último (FIM). */
    private Token tokenAtual() {
        if (pos >= tokens.size()) {
            return tokens.get(tokens.size() - 1);
        }
        return tokens.get(pos);
    }

    /** O token atual é deste tipo? Só olha, não avança. */
    private boolean verificar(TipoToken tipo) {
        return tokenAtual().getTipoToken() == tipo;
    }

    /** O token atual é deste tipo E tem UM destes lexemas? Só olha, não avança. */
    private boolean verificar(TipoToken tipo, String... lexemas) {
        if (!verificar(tipo)) {
            return false;
        }
        for (String lexema : lexemas) {
            if (tokenAtual().getToken().equals(lexema)) {
                return true;
            }
        }
        return false;
    }

    /** literal = literal_inteiro | literal_real | literal_logico | literal_caractere | literal_cadeia ; */
    private boolean verificarLiteral() {
        return verificar(TipoToken.LITERAL_INTEIRO) || verificar(TipoToken.LITERAL_REAL)
                || verificar(TipoToken.LITERAL_CARACTERE) || verificar(TipoToken.LITERAL_CADEIA)
                || verificar(TipoToken.PALAVRA_RESERVADA, "verdadeiro", "falso");
    }

    /** Exige um token deste tipo: se for, avança e o devolve; se não, erro. */
    private Token consumir(TipoToken tipo) {
        if (!verificar(tipo)) {
            throw erro(descrever(tipo));
        }
        return avancar();
    }

    /** Exige um token deste tipo com este lexema (ex.: a palavra "inicio"). */
    private Token consumir(TipoToken tipo, String lexema) {
        if (!verificar(tipo, lexema)) {
            throw erro("'" + lexema + "'");
        }
        return avancar();
    }

    private Token avancar() {
        Token atual = tokenAtual();
        pos++;
        return atual;
    }

    /** Monta o erro "esperado X, encontrado Y" na posição do token atual. */
    private ErroSintatico erro(String esperado) {
        Token t = tokenAtual();
        return new ErroSintatico("esperado " + esperado + ", encontrado " + descrever(t),
                t.getLinha(), t.getColuna());
    }

    /** Como um token aparece na mensagem de erro. */
    private static String descrever(Token t) {
        return switch (t.getTipoToken()) {
            case NL -> "fim de linha";
            case FIM -> "fim do arquivo";
            default -> "'" + t.getToken() + "'";
        };
    }

    /** Como um tipo de token esperado aparece na mensagem de erro. */
    private static String descrever(TipoToken tipo) {
        return switch (tipo) {
            case NL -> "fim de linha";
            case FIM -> "fim do arquivo";
            case IDENTIFICADOR -> "um identificador";
            default -> tipo.name().toLowerCase().replace('_', ' ');
        };
    }
}
