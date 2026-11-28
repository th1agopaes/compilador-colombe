package ec.comp.semantico;

import ec.comp.ast.Posicao;

/** Aviso semântico: o programa é válido, mas tem algo suspeito (variável nunca usada, módulo nunca chamado). */
public record AvisoSemantico(Posicao pos, String mensagem) {

    @Override
    public String toString() {
        return "Aviso semântico [linha " + pos.linha() + ", coluna " + pos.coluna() + "]: " + mensagem;
    }
}
