package ec.comp.gerador;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import ec.comp.ast.Bloco;
import ec.comp.ast.Comando;
import ec.comp.ast.Declaracao;
import ec.comp.ast.Expressao;
import ec.comp.ast.Programa;
import ec.comp.ast.TipoDeclarado;
import ec.comp.model.TipoToken;
import ec.comp.semantico.Tipo;

/**
 * Gerador de código da Colombe: percorre a AST (já aprovada pelo semântico)
 * e escreve um programa Python 3 equivalente.
 *
 * Mesmo estilo do semântico: um método por tipo de nó, com switch sobre os records.
 * Custo: O(n), uma visita por nó da AST.
 */
public class GeradorPython {

    // =====================================================================
    //  1. Estado do gerador
    // =====================================================================

    /** palavras do Python (e nomes que o código gerado usa) que não podem ser identificadores */
    private static final Set<String> RESERVADOS_PYTHON = Set.of(
            "False", "None", "True", "and", "as", "assert", "async", "await", "break", "class",
            "continue", "def", "del", "elif", "else", "except", "finally", "for", "from", "global",
            "if", "import", "in", "is", "lambda", "nonlocal", "not", "or", "pass", "raise",
            "return", "try", "while", "with", "yield",
            "print", "input", "int", "float", "range", "copy", "main", "cb_incrementa");

    private static final String INDENTACAO = "    ";

    /** tipo de cada expressão, calculado pelo semântico (AST decorada) */
    private final Map<Expressao, Tipo> tipos;

    private final StringBuilder codigo = new StringBuilder();
    private int nivel;

    /** todos os módulos, para saber na chamada quais parâmetros são ref */
    private final Map<String, Declaracao.Modulo> modulos = new HashMap<>();
    /** variáveis globais: cada def precisa de "global x" para alterá-las */
    private final List<String> variaveisGlobais = new ArrayList<>();
    /** parâmetros ref primitivos do módulo que está sendo gerado (voltam no return) */
    private List<String> refsDoModuloAtual = List.of();

    private boolean usaCopy;
    private boolean usaIncrementa;

    public GeradorPython(Map<Expressao, Tipo> tipos) {
        this.tipos = tipos;
    }

    /** Ponto de entrada: devolve o programa Python inteiro. */
    public String gerar(Programa programa) {
        for (Declaracao d : programa.globais()) {
            switch (d) {
                case Declaracao.Modulo m -> modulos.put(m.nome(), m);
                case Declaracao.Variavel v -> variaveisGlobais.add(nome(v.nome()));
                default -> { }
            }
        }

        for (Declaracao d : programa.globais()) {        // mesma ordem do fonte
            gerarDeclaracao(d);
        }
        gerarPrincipal(programa.principal());

        return cabecalho(programa.nome()) + codigo;
    }

    // =====================================================================
    //  2. Declarações
    // =====================================================================

    private void gerarDeclaracao(Declaracao d) {
        switch (d) {
            case Declaracao.Constante c -> linha(nome(c.nome()) + " = " + expr(c.valor()));
            case Declaracao.Variavel v -> gerarVariavel(v);
            case Declaracao.Registro r -> gerarRegistro(r);
            case Declaracao.Modulo m -> gerarModulo(m);
        }
    }

    /** var x: int = 5  ->  x = 5 ;  var v: vetor[3] de real  ->  v = [0.0 for _ in range(3)] */
    private void gerarVariavel(Declaracao.Variavel v) {
        String valor = v.valorInicial() == null ? valorPadrao(v.tipo()) : valor(v.valorInicial());
        linha(nome(v.nome()) + " = " + valor);
    }

    /** registro vira classe; o __init__ põe o valor padrão de cada campo */
    private void gerarRegistro(Declaracao.Registro r) {
        linhaEmBranco();
        linha("class " + nome(r.nome()) + ":");
        nivel++;
        linha("def __init__(self):");
        nivel++;
        for (Declaracao.Campo campo : r.campos()) {
            linha("self." + nome(campo.nome()) + " = " + valorPadrao(campo.tipo()));
        }
        nivel -= 2;
        linhaEmBranco();
    }

    private void gerarModulo(Declaracao.Modulo m) {
        List<String> parametros = new ArrayList<>();
        List<String> refsPrimitivos = new ArrayList<>();
        List<String> copiasPorValor = new ArrayList<>();
        for (Declaracao.Parametro p : m.parametros()) {
            String nomeP = nome(p.nome());
            parametros.add(nomeP);
            boolean primitivo = p.tipo() instanceof TipoDeclarado.Primitivo;
            if (p.ref() && primitivo) {
                refsPrimitivos.add(nomeP);          // valor-resultado: volta no return
            } else if (!p.ref() && !primitivo) {
                copiasPorValor.add(nomeP);          // por valor: o módulo trabalha numa cópia
            }
        }

        linhaEmBranco();
        linha("def " + nome(m.nome()) + "(" + String.join(", ", parametros) + "):");
        nivel++;
        Set<String> locais = new LinkedHashSet<>(parametros);
        m.corpo().variaveis().forEach(v -> locais.add(nome(v.nome())));
        declararGlobais(locais);
        for (String p : copiasPorValor) {
            usaCopy = true;
            linha(p + " = copy.deepcopy(" + p + ")");
        }

        refsDoModuloAtual = refsPrimitivos;
        gerarBloco(m.corpo());
        if (!refsPrimitivos.isEmpty() && vazio(m)) {    // módulo vazio não tem retorna: devolve no fim
            linha("return " + String.join(", ", refsPrimitivos));
        }
        refsDoModuloAtual = List.of();
        nivel--;
        linhaEmBranco();
    }

    /** inicio ... fim  ->  def main(): ... + if __name__ == "__main__": main() */
    private void gerarPrincipal(Bloco principal) {
        linhaEmBranco();
        linha("def main():");
        nivel++;
        Set<String> locais = new LinkedHashSet<>();
        principal.variaveis().forEach(v -> locais.add(nome(v.nome())));
        declararGlobais(locais);
        gerarBloco(principal);
        nivel--;
        linhaEmBranco();
        linhaEmBranco();
        linha("if __name__ == \"__main__\":");
        nivel++;
        linha("main()");
        nivel--;
    }

    /** global x, y: sem isso, "x = ..." dentro da def criaria uma variável local nova */
    private void declararGlobais(Set<String> locais) {
        List<String> globais = variaveisGlobais.stream().filter(g -> !locais.contains(g)).toList();
        if (!globais.isEmpty()) {
            linha("global " + String.join(", ", globais));
        }
    }

    private void gerarBloco(Bloco bloco) {
        bloco.variaveis().forEach(this::gerarVariavel);
        gerarComandos(bloco.comandos(), bloco.variaveis().isEmpty());
    }

    private static boolean vazio(Declaracao.Modulo m) {
        return m.retorno() instanceof TipoDeclarado.Primitivo p && p.nome().equals("vazio");
    }

    // =====================================================================
    //  3. Comandos
    // =====================================================================

    /** Gera a lista; se ficar vazia, gera "pass" (bloco vazio é erro no Python). */
    private void gerarComandos(List<Comando> comandos, boolean precisaPass) {
        if (comandos.isEmpty() && precisaPass) {
            linha("pass");
        }
        comandos.forEach(this::gerarComando);
    }

    private void gerarComando(Comando comando) {
        switch (comando) {
            case Comando.Atribuicao a -> linha(variavel(a.alvo()) + " = " + valor(a.valor()));
            case Comando.Incremento i -> linha(variavel(i.alvo()) + (i.operador().equals("++") ? " += 1" : " -= 1"));
            case Comando.Chamada c -> gerarChamadaComando(c.chamada());
            case Comando.Se se -> {
                linha("if " + expr(se.condicao()) + ":");
                corpo(se.entao());
                if (!se.senao().isEmpty()) {
                    linha("else:");
                    corpo(se.senao());
                }
            }
            case Comando.Enquanto e -> {
                linha("while " + expr(e.condicao()) + ":");
                corpo(e.corpo());
            }
            case Comando.Repita r -> {                   // repita ... ate cond: testa no FIM
                linha("while True:");
                nivel++;
                r.corpo().forEach(this::gerarComando);
                linha("if " + expr(r.condicao()) + ":");
                nivel++;
                linha("break");
                nivel -= 2;
            }
            case Comando.Para p -> {
                linha("for " + variavel(p.controle()) + " in " + faixa(p) + ":");
                corpo(p.corpo());
            }
            case Comando.Leia l -> linha(variavel(l.alvo()) + " = " + leitura(tipos.get(l.alvo())));
            case Comando.Escreve e -> linha("print(" + String.join(", ", e.valores().stream().map(this::escrita).toList())
                    + ", sep=\"\", end=\"\")");
            case Comando.Retorna r -> {
                List<String> valores = new ArrayList<>();
                valores.add(expr(r.valor()));
                valores.addAll(refsDoModuloAtual);
                linha("return " + String.join(", ", valores));
            }
        }
    }

    /** corpo de se/enquanto/para: um nível a mais de indentação */
    private void corpo(List<Comando> comandos) {
        nivel++;
        gerarComandos(comandos, true);
        nivel--;
    }

    /** para i de a ate b [passo p]: o "ate" é INCLUSIVO, o range do Python não */
    private String faixa(Comando.Para p) {
        String de = expr(p.de());
        if (p.passo() == null) {
            return "range(" + de + ", " + somar(p.ate(), 1) + ")";
        }
        String passo = expr(p.passo());
        return switch (sinal(p.passo())) {
            case 1 -> "range(" + de + ", " + somar(p.ate(), 1) + ", " + passo + ")";
            case -1 -> "range(" + de + ", " + somar(p.ate(), -1) + ", " + passo + ")";
            default -> "range(" + de + ", " + expr(p.ate()) + " + (1 if " + passo + " > 0 else -1), " + passo + ")";
        };
    }

    /** ate + 1 (ou - 1) simplificado: 9 -> 10 ; N - 1 -> N ; senão, "ate + 1" */
    private String somar(Expressao ate, int delta) {
        if (ate instanceof Expressao.Literal l && l.tipoToken() == TipoToken.LITERAL_INTEIRO) {
            return String.valueOf(Integer.parseInt(l.texto()) + delta);
        }
        String opDesfeito = delta > 0 ? "-" : "+";      // N - 1 + 1 = N ; N + 1 - 1 = N
        if (ate instanceof Expressao.Binaria b && b.operador().equals(opDesfeito)
                && b.direita() instanceof Expressao.Literal l && l.texto().equals("1")) {
            return expr(b.esquerda());
        }
        return expr(ate, PREC_ADITIVO) + (delta > 0 ? " + 1" : " - 1");
    }

    /** sinal do passo quando ele é um literal (1, -1); 0 = só se sabe na execução */
    private static int sinal(Expressao passo) {
        if (passo instanceof Expressao.Literal l && l.tipoToken() == TipoToken.LITERAL_INTEIRO) {
            return 1;
        }
        if (passo instanceof Expressao.Unaria u && u.operador().equals("-")
                && u.operando() instanceof Expressao.Literal l && l.tipoToken() == TipoToken.LITERAL_INTEIRO) {
            return -1;
        }
        return 0;
    }

    /** leia(x): input() devolve texto, então converte conforme o tipo do alvo */
    private static String leitura(Tipo tipo) {
        return switch (tipo) {
            case Tipo.Primitivo.INT -> "int(input())";
            case Tipo.Primitivo.REAL -> "float(input())";
            case Tipo.Primitivo.LOGICO -> "input().strip() == \"verdadeiro\"";
            case Tipo.Primitivo.CARACTERE -> "input()[:1]";
            default -> "input()";
        };
    }

    /** escreve: logico aparece como verdadeiro/falso, não True/False */
    private String escrita(Expressao e) {
        String texto = expr(e);
        return tipos.get(e) == Tipo.Primitivo.LOGICO ? "(\"verdadeiro\" if " + texto + " else \"falso\")" : texto;
    }

    /** Chamada como comando: se o módulo tem ref primitivo, os valores voltam no return. */
    private void gerarChamadaComando(Expressao.Chamada c) {
        List<String> destinos = destinosRef(c);
        if (destinos.isEmpty()) {
            linha(chamada(c));
            return;
        }
        if (!vazio(modulos.get(c.nome()))) {
            destinos.add(0, "_");                       // "_" descarta o valor de retorno
        }
        linha(String.join(", ", destinos) + " = " + chamada(c));
    }

    /** argumentos que recebem de volta o valor de um parâmetro ref primitivo */
    private List<String> destinosRef(Expressao.Chamada c) {
        List<String> destinos = new ArrayList<>();
        List<Declaracao.Parametro> parametros = modulos.get(c.nome()).parametros();
        for (int i = 0; i < parametros.size(); i++) {
            Declaracao.Parametro p = parametros.get(i);
            if (p.ref() && p.tipo() instanceof TipoDeclarado.Primitivo) {
                destinos.add(variavel((Expressao.Variavel) c.argumentos().get(i)));
            }
        }
        return destinos;
    }

    // =====================================================================
    //  4. Expressões (com parênteses só onde o Python precisa)
    // =====================================================================

    // precedência no PYTHON (maior = liga mais forte)
    private static final int PREC_OU = 1, PREC_E = 2, PREC_NAO = 3, PREC_COMPARACAO = 4,
            PREC_ADITIVO = 5, PREC_MULT = 6, PREC_UNARIO = 7, PREC_POTENCIA = 8, PREC_ATOMO = 9;

    /** valor que vai ser guardado: vetor/matriz/registro é COPIADO (em Colombe, atribuição copia) */
    private String valor(Expressao e) {
        if (tipos.get(e) instanceof Tipo.Vetor || tipos.get(e) instanceof Tipo.Matriz
                || tipos.get(e) instanceof Tipo.Registro) {
            usaCopy = true;
            return "copy.deepcopy(" + expr(e) + ")";
        }
        return expr(e);
    }

    private String expr(Expressao e) {
        return expr(e, 0);
    }

    /** Gera e e põe parênteses se a precedência dela for menor que a mínima pedida. */
    private String expr(Expressao e, int minimo) {
        String texto = switch (e) {
            case Expressao.Literal l -> literal(l);
            case Expressao.Variavel v -> variavel(v);
            case Expressao.Chamada c -> {
                if (!destinosRef(c).isEmpty()) {
                    throw new ErroGeracao(c.pos(), "chamada de '" + c.nome()
                            + "' (com parâmetro ref primitivo) dentro de expressão: use-a como comando");
                }
                yield chamada(c);
            }
            case Expressao.Binaria b -> binaria(b);
            case Expressao.Unaria u -> u.operador().equals("nao")
                    ? "not " + expr(u.operando(), PREC_NAO)
                    : "-" + expr(u.operando(), PREC_UNARIO);
            case Expressao.Incremento i -> incremento(i);
        };
        return precedencia(e) < minimo ? "(" + texto + ")" : texto;
    }

    private static int precedencia(Expressao e) {
        return switch (e) {
            case Expressao.Binaria b -> precedencia(b.operador());
            case Expressao.Unaria u -> u.operador().equals("nao") ? PREC_NAO : PREC_UNARIO;
            default -> PREC_ATOMO;                      // literal, variável, chamada, incremento (já vem entre parênteses)
        };
    }

    private static int precedencia(String opColombe) {
        return switch (opColombe) {
            case "ou" -> PREC_OU;
            case "e" -> PREC_E;
            case "xou", "==", "!=", "<", ">", "<=", ">=" -> PREC_COMPARACAO;
            case "+", "-" -> PREC_ADITIVO;
            case "*", "/", "div", "mod" -> PREC_MULT;
            default -> PREC_POTENCIA;                   // ^
        };
    }

    private String binaria(Expressao.Binaria b) {
        int p = precedencia(b.operador());
        String esquerda;
        String direita;
        if (p == PREC_POTENCIA) {                       // ^ associa à direita: (a^b)^c precisa de parênteses
            esquerda = expr(b.esquerda(), p + 1);
            direita = expr(b.direita(), p);
        } else if (p == PREC_COMPARACAO) {              // Python encadeia a < b < c: proíbe com parênteses
            esquerda = expr(b.esquerda(), p + 1);
            direita = expr(b.direita(), p + 1);
        } else {                                        // à esquerda: a - (b - c) precisa de parênteses
            esquerda = expr(b.esquerda(), p);
            direita = expr(b.direita(), p + 1);
        }
        return esquerda + " " + operadorPython(b.operador()) + " " + direita;
    }

    private static String operadorPython(String op) {
        return switch (op) {
            case "e" -> "and";
            case "ou" -> "or";
            case "xou" -> "!=";                         // entre logicos, "ou exclusivo" = diferentes
            case "div" -> "//";
            case "mod" -> "%";
            case "^" -> "**";
            default -> op;                              // + - * / == != < > <= >=
        };
    }

    private static String literal(Expressao.Literal l) {
        return switch (l.texto()) {
            case "verdadeiro" -> "True";
            case "falso" -> "False";
            default -> l.texto();                       // números, 'c' e "texto" já valem em Python
        };
    }

    /** turma[i].nome -> turma[i].nome (só renomeia o que bater com palavra do Python) */
    private String variavel(Expressao.Variavel v) {
        return variavel(v, v.seletores().size());
    }

    /** Variável com só os primeiros n seletores (para o incremento de elemento). */
    private String variavel(Expressao.Variavel v, int n) {
        StringBuilder texto = new StringBuilder(nome(v.nome()));
        for (Expressao.Seletor s : v.seletores().subList(0, n)) {
            texto.append(switch (s) {
                case Expressao.Seletor.Indice i -> "[" + expr(i.indice()) + "]";
                case Expressao.Seletor.Campo c -> "." + nome(c.nome());
            });
        }
        return texto.toString();
    }

    private String chamada(Expressao.Chamada c) {
        return nome(c.nome()) + "(" + String.join(", ", c.argumentos().stream().map(this::expr).toList()) + ")";
    }

    /** x++ dentro de expressão: o Python não tem ++, então usa := (nome) ou o auxiliar (elemento) */
    private String incremento(Expressao.Incremento i) {
        int delta = i.operador().equals("++") ? 1 : -1;
        Expressao.Variavel alvo = i.alvo();
        if (alvo.seletores().isEmpty()) {
            String x = nome(alvo.nome());
            String novo = "(" + x + " := " + x + (delta > 0 ? " + 1)" : " - 1)");
            return i.prefixo() ? novo : "(" + novo + (delta > 0 ? " - 1)" : " + 1)");
        }
        usaIncrementa = true;
        int n = alvo.seletores().size();
        String chave = switch (alvo.seletores().get(n - 1)) {
            case Expressao.Seletor.Indice ind -> expr(ind.indice());
            case Expressao.Seletor.Campo c -> "\"" + nome(c.nome()) + "\"";
        };
        return "cb_incrementa(" + variavel(alvo, n - 1) + ", " + chave + ", " + delta + ", "
                + (i.prefixo() ? "True" : "False") + ")";
    }

    // =====================================================================
    //  5. Tipos -> valor padrão
    // =====================================================================

    private String valorPadrao(TipoDeclarado tipo) {
        return switch (tipo) {
            case TipoDeclarado.Primitivo p -> switch (p.nome()) {
                case "int" -> "0";
                case "real" -> "0.0";
                case "logico" -> "False";
                default -> "\"\"";                      // caractere e cadeia
            };
            case TipoDeclarado.Registro r -> nome(r.nome()) + "()";
            // compreensão cria um objeto NOVO por posição; [x] * n repetiria o MESMO objeto
            case TipoDeclarado.Vetor v -> "[" + valorPadrao(v.base()) + " for _ in range(" + tamanho(v.tamanho()) + ")]";
            case TipoDeclarado.Matriz m -> "[[" + valorPadrao(m.base()) + " for _ in range(" + tamanho(m.colunas())
                    + ")] for _ in range(" + tamanho(m.linhas()) + ")]";
        };
    }

    private String tamanho(TipoDeclarado.Tamanho t) {
        return t.literal() ? t.texto() : nome(t.texto());
    }

    // =====================================================================
    //  6. Saída: nomes, linhas e cabeçalho
    // =====================================================================

    /** Identificador que é palavra do Python ganha "_" no fim: print -> print_ */
    private static String nome(String identificador) {
        return RESERVADOS_PYTHON.contains(identificador) ? identificador + "_" : identificador;
    }

    private void linha(String texto) {
        codigo.append(INDENTACAO.repeat(nivel)).append(texto).append('\n');
    }

    private void linhaEmBranco() {
        if (!codigo.isEmpty() && !codigo.toString().endsWith("\n\n")) {
            codigo.append('\n');
        }
    }

    private String cabecalho(String programa) {
        StringBuilder topo = new StringBuilder();
        topo.append("# Gerado pelo compilador Colombe a partir do programa ").append(programa).append('\n');
        if (usaCopy) {
            topo.append("import copy\n");
        }
        if (usaIncrementa) {
            topo.append("""

                    def cb_incrementa(alvo, chave, delta, prefixo):
                        # x[i]++ ou x.campo++ dentro de expressao (o Python nao tem ++)
                        if isinstance(chave, str):
                            antigo = getattr(alvo, chave)
                            setattr(alvo, chave, antigo + delta)
                        else:
                            antigo = alvo[chave]
                            alvo[chave] = antigo + delta
                        return antigo + delta if prefixo else antigo
                    """);
        }
        topo.append('\n');
        return topo.toString();
    }
}
