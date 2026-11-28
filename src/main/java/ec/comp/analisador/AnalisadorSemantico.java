package ec.comp.analisador;

import static ec.comp.semantico.Tipo.Primitivo.ERRO;
import static ec.comp.semantico.Tipo.Primitivo.INT;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import ec.comp.ast.Bloco;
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
    private String nomePrograma;

    /** Analisa o programa inteiro e devolve os erros (lista vazia = programa válido). */
    public List<ErroSemantico> analisar(Programa programa) {
        nomePrograma = programa.nome();
        tabela.abrirEscopo();                           // escopo global
        for (Declaracao declaracao : programa.globais()) {
            analisarDeclaracao(declaracao);
        }
        tabela.abrirEscopo();                           // escopo do bloco principal
        analisarBloco(programa.principal());
        tabela.fecharEscopo();
        tabela.fecharEscopo();
        return erros;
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
        declarar(new Simbolo.Constante(c.nome(), c.pos(), tipo, valorInteiro(c.valor())));
    }

    private void declararVariavel(Declaracao.Variavel v) {
        Tipo tipo = resolverTipo(v.tipo());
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
        declarar(new Simbolo.Modulo(m.nome(), m.pos(), parametros, resolverTipo(m.retorno())));

        tabela.abrirEscopo();                           // parâmetros + variáveis locais
        for (Simbolo.Parametro p : parametros) {
            declarar(new Simbolo.Variavel(p.nome(), p.pos(), p.tipo()));
        }
        analisarBloco(m.corpo());
        tabela.fecharEscopo();
    }

    /** bloco = { declaracao_variavel } , { comando } ; (os comandos entram no Módulo 8) */
    private void analisarBloco(Bloco bloco) {
        for (Declaracao.Variavel variavel : bloco.variaveis()) {
            declararVariavel(variavel);
        }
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
            case Simbolo.Constante c when c.tipo() == INT -> c.valor() == null ? 0 : conferirPositivo(tamanho, c.valor());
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
