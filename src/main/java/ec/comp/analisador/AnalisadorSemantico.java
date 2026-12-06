package ec.comp.analisador;



import static ec.comp.semantico.Tipo.Primitivo.CADEIA;
import static ec.comp.semantico.Tipo.Primitivo.CARACTERE;
import static ec.comp.semantico.Tipo.Primitivo.ERRO;
import static ec.comp.semantico.Tipo.Primitivo.INT;
import static ec.comp.semantico.Tipo.Primitivo.LOGICO;
import static ec.comp.semantico.Tipo.Primitivo.REAL;
import static ec.comp.semantico.Tipo.Primitivo.VAZIO;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Set;
import java.util.IdentityHashMap;



import ec.comp.ast.Bloco;
import ec.comp.ast.Comando;
import ec.comp.ast.Declaracao;
import ec.comp.ast.Expressao;
import ec.comp.ast.Posicao;
import ec.comp.ast.Programa;
import ec.comp.ast.TipoDeclarado;
import ec.comp.model.TipoToken;
import ec.comp.semantico.ErroSemantico;
import ec.comp.semantico.Simbolo;
import ec.comp.semantico.TabelaDeSimbolos;
import ec.comp.semantico.Tipo;
import ec.comp.semantico.AvisoSemantico;

/**
 * Analisador semântico da Colombe: percorre a AST e confere as regras que a
 * gramática livre de contexto não consegue expressar (Seção 8 da especificação).
 *
 * Uma única passada, na ordem do texto: um nome só existe DEPOIS da sua declaração.
 * Diferente do sintático, não para no primeiro erro: junta todos numa lista.
 */
public class AnalisadorSemantico {

       private final TabelaDeSimbolos tabela = new TabelaDeSimbolos();
    private final List<ErroSemantico> erros = new ArrayList<>();
    private final List<AvisoSemantico> avisos = new ArrayList<>();
    /** símbolos que apareceram em algum uso (para avisar os que nunca foram usados) */
    private final Set<Simbolo> usados = new HashSet<>();
    private String nomePrograma;
    /** tipo calculado de cada expressão: o gerador de código usa (AST decorada) */
    private final Map<Expressao, Tipo> tipos = new IdentityHashMap<>();

    /** módulo cujo corpo está sendo analisado (null no bloco principal) */
    private Simbolo.Modulo moduloAtual;
    private boolean encontrouRetorna;

    /** Analisa o programa inteiro e devolve os erros (lista vazia = programa válido). */
    public List<ErroSemantico> analisar(Programa programa) {
        nomePrograma = programa.nome();
        tabela.abrirEscopo();                           // escopo global
        for (Declaracao declaracao : programa.globais()) {
            analisarDeclaracao(declaracao);
        }
        tabela.abrirEscopo();                           // escopo do bloco principal
        analisarBloco(programa.principal());
        avisarNaoUsados(tabela.fecharEscopo());
        avisarNaoUsados(tabela.fecharEscopo());
        avisos.sort(Comparator.comparing((AvisoSemantico a) -> a.pos().linha()).thenComparing(a -> a.pos().coluna()));
        return erros;
    }

    /** Avisos gerados na última análise (não impedem o programa de ser válido). */
    public List<AvisoSemantico> getAvisos() {
        return avisos;
    }

    /** Tipo de cada expressão da última análise (chave = o próprio nó da AST). */
    public Map<Expressao, Tipo> getTipos() {
        return tipos;
    }

    // =====================================================================
    //  Declarações
    // =====================================================================

    private void analisarDeclaracao(Declaracao declaracao) {
        switch (declaracao) {
            case Declaracao.Constante c -> declararConstante(c);
            case Declaracao.Variavel v -> declararVariavel(v);
            case Declaracao.Registro r -> declararRegistro(r);
            case Declaracao.Modulo m -> declararModulo(m);
        }
    }

    private void declararConstante(Declaracao.Constante c) {
        Tipo tipo = resolverTipo(c.tipo());
        conferirAtribuicao(tipo, tipoDe(c.valor()), c.pos(), "a constante '" + c.nome() + "'");
        declarar(new Simbolo.Constante(c.nome(), c.pos(), tipo, valorInteiro(c.valor())));
    }

    private void declararVariavel(Declaracao.Variavel v) {
        Tipo tipo = resolverTipo(v.tipo());
        if (v.valorInicial() != null) {         // o valor é analisado ANTES de declarar: "var x: int = x" é erro
            conferirAtribuicao(tipo, tipoDe(v.valorInicial()), v.pos(), "'" + v.nome() + "'");
        }
        declarar(new Simbolo.Variavel(v.nome(), v.pos(), tipo));
    }

    private void declararRegistro(Declaracao.Registro r) {
        Map<String, Tipo> campos = new LinkedHashMap<>();
        for (Declaracao.Campo campo : r.campos()) {
            Tipo tipo = resolverTipo(campo.tipo());
            if (campos.putIfAbsent(campo.nome(), tipo) != null) {
                erro(campo.pos(), "campo '" + campo.nome() + "' repetido no registro '" + r.nome() + "'");
            }
        }
        declarar(new Simbolo.Registro(r.nome(), r.pos(), new Tipo.Registro(r.nome(), campos)));
    }

    private void declararModulo(Declaracao.Modulo m) {
        List<Simbolo.Parametro> parametros = new ArrayList<>();
        for (Declaracao.Parametro p : m.parametros()) {
            parametros.add(new Simbolo.Parametro(p.nome(), p.pos(), resolverTipo(p.tipo()), p.ref()));
        }
        // declara ANTES de analisar o corpo: assim o módulo pode chamar a si mesmo (recursão)
        Simbolo.Modulo modulo = new Simbolo.Modulo(m.nome(), m.pos(), parametros, resolverTipo(m.retorno()));
        declarar(modulo);

        tabela.abrirEscopo();                           // parâmetros + variáveis locais
        for (Simbolo.Parametro p : parametros) {
            declarar(new Simbolo.Variavel(p.nome(), p.pos(), p.tipo()));
        }
        moduloAtual = modulo;
        encontrouRetorna = false;
        analisarBloco(m.corpo());
        if (!encontrouRetorna && modulo.retorno() != VAZIO && modulo.retorno() != ERRO) {
            erro(m.pos(), "o módulo '" + m.nome() + "' devolve " + modulo.retorno() + ", mas não tem retorna");
        }
        moduloAtual = null;
        avisarNaoUsados(tabela.fecharEscopo());
    }

    /** bloco = { declaracao_variavel } , { comando } ; */
    private void analisarBloco(Bloco bloco) {
        for (Declaracao.Variavel variavel : bloco.variaveis()) {
            declararVariavel(variavel);
        }
        analisarComandos(bloco.comandos());
    }

    /** Põe o símbolo no escopo atual, conferindo nome repetido e nome do programa. */
    private void declarar(Simbolo simbolo) {
        if (simbolo.nome().equals(nomePrograma)) {
            erro(simbolo.pos(), "'" + simbolo.nome() + "' tem o mesmo nome do programa");
        }
        Simbolo anterior = tabela.declarar(simbolo);
        if (anterior != null) {
            erro(simbolo.pos(), "'" + simbolo.nome() + "' já foi declarado na linha " + anterior.pos().linha());
        }
    }

    // =====================================================================
    //  Comandos
    // =====================================================================

    private void analisarComandos(List<Comando> comandos) {
        for (Comando comando : comandos) {
            analisarComando(comando);
        }
    }

    private void analisarComando(Comando comando) {
        switch (comando) {
            case Comando.Atribuicao a ->
                    conferirAtribuicao(tipoDoAlvo(a.alvo()), tipoDe(a.valor()), a.pos(), "'" + descrever(a.alvo()) + "'");
            case Comando.Incremento i -> tipoDoIncremento(i.pos(), i.operador(), i.alvo());
            case Comando.Chamada c -> tipoDaChamada(c.chamada());
            case Comando.Se se -> {
                exigir(LOGICO, tipoDe(se.condicao()), se.condicao().pos(), "a condição do se");
                analisarComandos(se.entao());
                analisarComandos(se.senao());
            }
            case Comando.Enquanto e -> {
                exigir(LOGICO, tipoDe(e.condicao()), e.condicao().pos(), "a condição do enquanto");
                analisarComandos(e.corpo());
            }
            case Comando.Repita r -> {
                analisarComandos(r.corpo());
                exigir(LOGICO, tipoDe(r.condicao()), r.condicao().pos(), "a condição do repita");
            }
            case Comando.Para p -> analisarPara(p);
            case Comando.Leia l -> {
                Tipo tipo = tipoDoAlvo(l.alvo());
                if (!(tipo instanceof Tipo.Primitivo)) {
                    erro(l.alvo().pos(), "leia só lê valores primitivos, e o alvo é " + tipo);
                }
            }
            case Comando.Escreve e -> {
                for (Expressao valor : e.valores()) {
                    Tipo tipo = tipoDe(valor);
                    if (!(tipo instanceof Tipo.Primitivo)) {
                        erro(valor.pos(), "escreve só mostra valores primitivos, e este é " + tipo);
                    }
                }
            }
            case Comando.Retorna r -> analisarRetorna(r);        }
    }

    /** retorna: só dentro de módulo que não seja vazio, com valor compatível com o tipo de retorno */
    private void analisarRetorna(Comando.Retorna r) {
        Tipo valor = tipoDe(r.valor());
        if (moduloAtual == null) {
            erro(r.pos(), "retorna só pode ser usado dentro de um módulo");
        } else if (moduloAtual.retorno() == VAZIO) {
            erro(r.pos(), "o módulo '" + moduloAtual.nome() + "' é vazio e não pode retornar valor");
        } else {
            encontrouRetorna = true;
            conferirAtribuicao(moduloAtual.retorno(), valor, r.pos(), "o retorno de '" + moduloAtual.nome() + "'");
        }
    }

    private void analisarPara(Comando.Para p) {
        exigir(INT, tipoDoAlvo(p.controle()), p.controle().pos(), "a variável de controle do para");
        exigir(INT, tipoDe(p.de()), p.de().pos(), "o início do para");
        exigir(INT, tipoDe(p.ate()), p.ate().pos(), "o fim do para");
        if (p.passo() != null) {
            exigir(INT, tipoDe(p.passo()), p.passo().pos(), "o passo do para");
        }
        analisarComandos(p.corpo());
    }

    // =====================================================================
    //  Expressões: cada uma devolve o seu Tipo (atributo sintetizado)
    // =====================================================================

    private Tipo tipoDe(Expressao e) {
        Tipo tipo = switch (e) {
            case Expressao.Literal l -> tipoDoLiteral(l);
            case Expressao.Variavel v -> tipoDaVariavel(v);
            case Expressao.Chamada c -> valorDaChamada(c);
            case Expressao.Binaria b -> tipoDaBinaria(b);
            case Expressao.Unaria u -> tipoDaUnaria(u);
            case Expressao.Incremento i -> tipoDoIncremento(i.pos(), i.operador(), i.alvo());
        };
        tipos.put(e, tipo);
        return tipo;
    }

    private static Tipo tipoDoLiteral(Expressao.Literal l) {
        return switch (l.tipoToken()) {
            case LITERAL_INTEIRO -> INT;
            case LITERAL_REAL -> REAL;
            case LITERAL_CARACTERE -> CARACTERE;
            case LITERAL_CADEIA -> CADEIA;
            default -> LOGICO;                          // verdadeiro / falso
        };
    }

    /** Nome da variável e depois cada seletor, da esquerda para a direita: turma -> [i] -> .nome */
    private Tipo tipoDaVariavel(Expressao.Variavel v) {
        Tipo tipo = switch (tabela.buscar(v.nome())) {
            case Simbolo.Variavel s -> usar(s, s.tipo());
            case Simbolo.Constante c -> usar(c, c.tipo());
            case null -> erroTipo(v.pos(), "'" + v.nome() + "' não declarado");
            case Simbolo outro -> erroTipo(v.pos(), "'" + v.nome() + "' é " + outro.categoria() + ", não uma variável");
        };
        for (Expressao.Seletor seletor : v.seletores()) {
            tipo = switch (seletor) {
                case Expressao.Seletor.Indice i -> indexar(tipo, i);
                case Expressao.Seletor.Campo c -> acessarCampo(tipo, c);
            };
        }
        tipos.put(v, tipo);   // alvos de atribuição/leia passam só por aqui
        return tipo;
    }

    /** v[i] devolve o elemento; m[i] devolve a linha i (um vetor), então m[i][j] devolve o elemento. */
    private Tipo indexar(Tipo tipo, Expressao.Seletor.Indice seletor) {
        exigir(INT, tipoDe(seletor.indice()), seletor.indice().pos(), "o índice");
        return switch (tipo) {
            case Tipo.Vetor v -> v.base();
            case Tipo.Matriz m -> new Tipo.Vetor(m.colunas(), m.base());
            default -> tipo == ERRO ? ERRO
                    : erroTipo(seletor.pos(), "[ ] só pode ser usado em vetor ou matriz, e o valor é " + tipo);
        };
    }

    private Tipo acessarCampo(Tipo tipo, Expressao.Seletor.Campo seletor) {
        if (tipo instanceof Tipo.Registro r) {
            Tipo campo = r.campos().get(seletor.nome());
            return campo != null ? campo
                    : erroTipo(seletor.pos(), "o registro '" + r.nome() + "' não tem o campo '" + seletor.nome() + "'");
        }
        return tipo == ERRO ? ERRO
                : erroTipo(seletor.pos(), "'." + seletor.nome() + "' só pode ser usado em registro, e o valor é " + tipo);
    }

    /** Alvo de atribuição, leia, ++ e --: precisa ser variável, porque constante não pode ser alterada. */
    private Tipo tipoDoAlvo(Expressao.Variavel alvo) {
        if (tabela.buscar(alvo.nome()) instanceof Simbolo.Constante) {
            return erroTipo(alvo.pos(), "a constante '" + alvo.nome() + "' não pode ser alterada");
        }
        return tipoDaVariavel(alvo);
    }

    /** ++ e -- (comando ou expressão): só em variável numérica */
    private Tipo tipoDoIncremento(Posicao pos, String operador, Expressao.Variavel alvo) {
        Tipo tipo = tipoDoAlvo(alvo);
        if (tipo == ERRO || numerico(tipo)) {
            return tipo;
        }
        return erroTipo(pos, "operador '" + operador + "' precisa de variável numérica, mas '"
                + descrever(alvo) + "' é " + tipo);
    }

    /** Chamada de módulo (como comando ou como valor): o módulo existe? os argumentos batem? */
    private Tipo tipoDaChamada(Expressao.Chamada c) {
        List<Tipo> argumentos = c.argumentos().stream().map(this::tipoDe).toList();
        return switch (tabela.buscar(c.nome())) {
            case Simbolo.Modulo m -> {
                conferirArgumentos(c, m, argumentos);
                yield usar(m, m.retorno());
            }
            case null -> erroTipo(c.pos(), "módulo '" + c.nome() + "' não declarado");
            case Simbolo outro -> erroTipo(c.pos(), "'" + c.nome() + "' é " + outro.categoria() + ", não um módulo");
        };
    }

    /** Chamada usada como VALOR (dentro de expressão): módulo vazio não devolve nada. */
    private Tipo valorDaChamada(Expressao.Chamada c) {
        Tipo retorno = tipoDaChamada(c);
        if (retorno == VAZIO) {
            return erroTipo(c.pos(), "o módulo '" + c.nome() + "' é vazio e não devolve valor");
        }
        return retorno;
    }

    /** Quantidade e tipo dos argumentos; argumento de parâmetro ref precisa ser variável (e não constante). */
    private void conferirArgumentos(Expressao.Chamada c, Simbolo.Modulo m, List<Tipo> argumentos) {
        List<Simbolo.Parametro> parametros = m.parametros();
        if (argumentos.size() != parametros.size()) {
            erro(c.pos(), "o módulo '" + m.nome() + "' espera " + parametros.size()
                    + " argumento(s), mas recebeu " + argumentos.size());
            return;
        }
        for (int i = 0; i < parametros.size(); i++) {
            Simbolo.Parametro parametro = parametros.get(i);
            Expressao argumento = c.argumentos().get(i);
            Tipo tipo = argumentos.get(i);
            if (!parametro.ref()) {                                     // por valor: vale a regra da atribuição
                if (!podeAtribuir(parametro.tipo(), tipo)) {
                    erroArgumento(m, i, argumento, tipo);
                }
            } else if (!(argumento instanceof Expressao.Variavel v)) {  // por referência: precisa ser variável
                erro(argumento.pos(), "o parâmetro '" + parametro.nome() + "' é ref: o argumento precisa ser uma variável");
            } else if (tabela.buscar(v.nome()) instanceof Simbolo.Constante) {
                erro(argumento.pos(), "a constante '" + v.nome() + "' não pode ser passada para o parâmetro ref '"
                        + parametro.nome() + "'");
            } else if (!mesmoTipo(parametro.tipo(), tipo)) {            // ... e do MESMO tipo
                erroArgumento(m, i, argumento, tipo);
            }
        }
    }

    private void erroArgumento(Simbolo.Modulo m, int i, Expressao argumento, Tipo tipo) {
        erro(argumento.pos(), "o argumento " + (i + 1) + " de '" + m.nome() + "' deveria ser "
                + m.parametros().get(i).tipo() + ", mas é " + tipo);
    }

    private Tipo tipoDaBinaria(Expressao.Binaria b) {
        Tipo esq = tipoDe(b.esquerda());
        Tipo dir = tipoDe(b.direita());
        if (esq == ERRO || dir == ERRO) {
            return ERRO;                                // o erro já foi registrado lá embaixo
        }
        String op = b.operador();
        Tipo resultado = switch (op) {
            case "+", "-", "*", "^" -> ambosNumericos(esq, dir) ? maior(esq, dir) : null;
            case "/" -> ambosNumericos(esq, dir) ? REAL : null;            // "/" sempre dá real
            case "div", "mod" -> esq == INT && dir == INT ? INT : null;
            case "<", ">", "<=", ">=" -> ambosNumericos(esq, dir) || (esq == CARACTERE && dir == CARACTERE) ? LOGICO : null;
            case "==", "!=" -> comparaveis(esq, dir) ? LOGICO : null;
            default -> esq == LOGICO && dir == LOGICO ? LOGICO : null;      // e, ou, xou
        };
        if (resultado == null) {                        // null = combinação de tipos inválida
            return erroTipo(b.pos(), "operador '" + op + "' precisa de " + exigencia(op)
                    + ", mas recebeu " + esq + " e " + dir);
        }
        if ((op.equals("/") || op.equals("div") || op.equals("mod")) && ehZero(b.direita())) {
            erro(b.direita().pos(), "divisão por zero");
        }
        return resultado;
    }

    private Tipo tipoDaUnaria(Expressao.Unaria u) {
        Tipo tipo = tipoDe(u.operando());
        if (tipo == ERRO) {
            return ERRO;
        }
        if (u.operador().equals("nao")) {
            return tipo == LOGICO ? LOGICO : erroTipo(u.pos(), "operador 'nao' precisa de logico, mas recebeu " + tipo);
        }
        return numerico(tipo) ? tipo : erroTipo(u.pos(), "operador '-' precisa de número, mas recebeu " + tipo);
    }

    // ---------- regras de tipo ----------

    private static boolean numerico(Tipo t) {
        return t == INT || t == REAL;
    }

    private static boolean ambosNumericos(Tipo a, Tipo b) {
        return numerico(a) && numerico(b);
    }

    /** int com int dá int; se um dos dois for real, dá real */
    private static Tipo maior(Tipo a, Tipo b) {
        return a == REAL || b == REAL ? REAL : INT;
    }

    /** == e != : números entre si, ou dois primitivos iguais (logico, caractere, cadeia) */
    private static boolean comparaveis(Tipo a, Tipo b) {
        return ambosNumericos(a, b) || (a == b && a instanceof Tipo.Primitivo && a != VAZIO);
    }

    private static String exigencia(String op) {
        return switch (op) {
            case "+", "-", "*", "/", "^" -> "números";
            case "div", "mod" -> "int";
            case "<", ">", "<=", ">=" -> "números ou caracteres";
            case "==", "!=" -> "valores do mesmo tipo";
            default -> "logico";
        };
    }

    /** O valor cabe no destino? Tipos iguais, ou int dentro de real (promoção). ERRO sempre cabe, para não repetir erro. */
    private static boolean podeAtribuir(Tipo destino, Tipo valor) {
        return destino == ERRO || valor == ERRO || destino.equals(valor) || (destino == REAL && valor == INT);
    }

    /** ref exige o MESMO tipo: o módulo vai escrever na variável do chamador */
    private static boolean mesmoTipo(Tipo a, Tipo b) {
        return a == ERRO || b == ERRO || a.equals(b);
    }

    private void conferirAtribuicao(Tipo destino, Tipo valor, Posicao pos, String alvo) {
        if (!podeAtribuir(destino, valor)) {
            erro(pos, "tipo incompatível: " + alvo + " é " + destino + " e o valor é " + valor);
        }
    }

    /** Registra erro se o tipo encontrado não for o esperado (e não for ERRO, que já foi reportado). */
    private void exigir(Tipo esperado, Tipo encontrado, Posicao pos, String oQue) {
        if (encontrado != ERRO && encontrado != esperado) {
            erro(pos, oQue + " precisa ser " + esperado + ", mas é " + encontrado);
        }
    }

    /** literal 0 ou 0.0, ou constante que vale 0 */
    private boolean ehZero(Expressao e) {
        if (e instanceof Expressao.Literal l && l.tipoToken() == TipoToken.LITERAL_REAL) {
            return Double.parseDouble(l.texto()) == 0;
        }
        return valorInteiro(e) instanceof Integer v && v == 0;
    }

    /** turma[i].nome vira "turma[...].nome" nas mensagens */
    private static String descrever(Expressao.Variavel v) {
        StringBuilder texto = new StringBuilder(v.nome());
        for (Expressao.Seletor seletor : v.seletores()) {
            texto.append(switch (seletor) {
                case Expressao.Seletor.Indice i -> "[...]";
                case Expressao.Seletor.Campo c -> "." + c.nome();
            });
        }
        return texto.toString();
    }

    // =====================================================================
    //  Tipos
    // =====================================================================

    /** Converte o tipo ESCRITO no código no Tipo do semântico, conferindo registros e tamanhos. */
    private Tipo resolverTipo(TipoDeclarado declarado) {
        return switch (declarado) {
            case TipoDeclarado.Primitivo p -> Tipo.Primitivo.valueOf(p.nome().toUpperCase());
            case TipoDeclarado.Registro r -> resolverRegistro(r);
            case TipoDeclarado.Vetor v -> new Tipo.Vetor(resolverTamanho(v.tamanho()), resolverTipo(v.base()));
            case TipoDeclarado.Matriz m -> new Tipo.Matriz(resolverTamanho(m.linhas()),
                    resolverTamanho(m.colunas()), resolverTipo(m.base()));
        };
    }

    /** tipo_base identificador: precisa ser um registro já declarado */
    private Tipo resolverRegistro(TipoDeclarado.Registro r) {
        return switch (tabela.buscar(r.nome())) {
            case Simbolo.Registro registro -> registro.tipo();
            case null -> erroTipo(r.pos(), "tipo '" + r.nome() + "' não declarado");
            case Simbolo outro -> erroTipo(r.pos(), "'" + r.nome() + "' é " + outro.categoria() + ", não um registro");
        };
    }

    /** tamanho de vetor/matriz: literal ou constante int, sempre > 0. Devolve 0 quando é inválido. */
    private int resolverTamanho(TipoDeclarado.Tamanho tamanho) {
        if (tamanho.literal()) {
            return conferirPositivo(tamanho, Integer.parseInt(tamanho.texto()));
        }
        String nome = tamanho.texto();
        return switch (tabela.buscar(nome)) {
            case Simbolo.Constante c when c.tipo() == INT -> {
                usar(c, c.tipo());
                yield c.valor() == null ? 0 : conferirPositivo(tamanho, c.valor());
            }
            case Simbolo.Constante c -> erroTamanho(tamanho, "a constante '" + nome + "' é " + c.tipo() + "; o tamanho precisa ser int");
            case null -> erroTamanho(tamanho, "'" + nome + "' não declarado");
            case Simbolo outro -> erroTamanho(tamanho, "o tamanho precisa ser uma constante, e '" + nome + "' é " + outro.categoria());
        };
    }

    private int conferirPositivo(TipoDeclarado.Tamanho tamanho, int valor) {
        if (valor <= 0) {
            return erroTamanho(tamanho, "o tamanho precisa ser maior que zero (encontrado " + valor + ")");
        }
        return valor;
    }

    /**
     * Valor inteiro de uma expressão que dá para calcular na compilação:
     * literal (5), menos unário (-5) ou outra constante (N). Senão, null.
     */
    private Integer valorInteiro(Expressao e) {
        return switch (e) {
            case Expressao.Literal l when l.tipoToken() == TipoToken.LITERAL_INTEIRO -> Integer.valueOf(l.texto());
            case Expressao.Unaria u when u.operador().equals("-") && valorInteiro(u.operando()) instanceof Integer v -> -v;
            case Expressao.Variavel v when v.seletores().isEmpty()
                    && tabela.buscar(v.nome()) instanceof Simbolo.Constante c -> c.valor();
            default -> null;
        };
    }

    // =====================================================================
    //  Avisos: declarado e nunca usado
    // =====================================================================

    /** Marca o símbolo como usado e devolve o tipo (para usar dentro de expressões). */
    private Tipo usar(Simbolo simbolo, Tipo tipo) {
        usados.add(simbolo);
        return tipo;
    }

    /** Chamado ao fechar um escopo: avisa o que foi declarado nele e nunca usado. */
    private void avisarNaoUsados(Collection<Simbolo> simbolos) {
        for (Simbolo simbolo : simbolos) {
            if (usados.contains(simbolo)) {
                continue;
            }
            String descricao = switch (simbolo) {
                case Simbolo.Variavel v -> "a variável '" + v.nome() + "' nunca é usada";
                case Simbolo.Constante c -> "a constante '" + c.nome() + "' nunca é usada";
                case Simbolo.Modulo m -> "o módulo '" + m.nome() + "' nunca é chamado";
                case Simbolo.Registro r -> null;        // registro sem uso não gera aviso
            };
            if (descricao != null) {
                avisos.add(new AvisoSemantico(simbolo.pos(), descricao));
            }
        }
    }

    // =====================================================================
    //  Erros
    // =====================================================================

    private void erro(Posicao pos, String mensagem) {
        erros.add(new ErroSemantico(pos, mensagem));
    }

    /** Registra o erro e devolve ERRO, para quem está calculando um tipo. */
    private Tipo erroTipo(Posicao pos, String mensagem) {
        erro(pos, mensagem);
        return ERRO;
    }

    /** Registra o erro e devolve 0, para quem está calculando um tamanho. */
    private int erroTamanho(TipoDeclarado.Tamanho tamanho, String mensagem) {
        erro(tamanho.pos(), mensagem);
        return 0;
    }
}
