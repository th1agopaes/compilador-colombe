package ec.comp.ast;

import java.util.List;


/** Raiz da árvore: o programa inteiro. */
public record Programa(Posicao pos, String nome, List<Declaracao> globais, Bloco principal) {}
