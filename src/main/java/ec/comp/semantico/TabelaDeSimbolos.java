package ec.comp.semantico;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Tabela de símbolos com escopos aninhados: uma PILHA de mapas nome -> símbolo.
 * Embaixo fica o escopo global; cada módulo (e o bloco principal) empilha o seu.
 *
 * Custo: declarar é O(1); buscar é O(p), com p = profundidade da pilha
 * (na Colombe, no máximo 2: global + módulo ou bloco principal).
 */
public class TabelaDeSimbolos {

    private final Deque<Map<String, Simbolo>> escopos = new ArrayDeque<>();

    public void abrirEscopo() {
        escopos.push(new LinkedHashMap<>());           // Linked: guarda a ordem de declaração
    }

    /** Fecha o escopo atual e devolve os símbolos que ele tinha (para os avisos de "nunca usado"). */
    public Collection<Simbolo> fecharEscopo() {
        return escopos.pop().values();
    }

    /** Declara no escopo atual. Se o nome já existia NESTE escopo, não troca e devolve o anterior. */
    public Simbolo declarar(Simbolo simbolo) {
        return escopos.peek().putIfAbsent(simbolo.nome(), simbolo);
    }

    /** Procura do escopo mais interno para o global; devolve null se não achar. */
    public Simbolo buscar(String nome) {
        for (Map<String, Simbolo> escopo : escopos) {   // ArrayDeque percorre do topo para a base
            Simbolo simbolo = escopo.get(nome);
            if (simbolo != null) {
                return simbolo;
            }
        }
        return null;
    }
}
