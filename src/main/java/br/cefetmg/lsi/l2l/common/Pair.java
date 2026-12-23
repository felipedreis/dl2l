package br.cefetmg.lsi.l2l.common;

/**
 * Created by felipe on 06/01/17.
 */
public class Pair <T,U> {

    public final T first;
    public final U second;


    public Pair(T firstValue, U secondValue){
        first = firstValue;
        second = secondValue;
    }

    @Override
    public String toString() {
        return "Pair[" + first.toString() + ";" + second.toString() + "]";
    }
}
