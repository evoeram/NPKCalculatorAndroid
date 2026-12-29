package ru.npk.calc;

import java.util.ArrayList;
import java.util.HashMap;

/** Этап 4.1: встроенная библиотека профилей питания.
 *  Значения мг/л — сводка открытых данных (WEGA-портал, Horticalc, стандартные
 *  гидропонные профили культур). Каждый профиль — одна культура с двумя фазами.
 *  Чистая Java — тестируется на JVM. */
public final class Profiles {

    public static class Preset {
        public final String name;
        public final HashMap<String, double[]> els = new HashMap<String, double[]>();
        public Preset(String name) { this.name = name; }
        /** v и c — мг/л на вегу и цветение. */
        public void put(String el, double v, double c) { els.put(el, new double[]{v, c}); }
    }

    private Profiles() { }

    public static ArrayList<Preset> all() {
        ArrayList<Preset> out = new ArrayList<Preset>();

        Preset salad = new Preset("Салат, листовая зелень");
        salad.put("N", 200, 200); salad.put("P", 55, 55); salad.put("K", 210, 210);
        salad.put("Ca", 180, 180); salad.put("Mg", 60, 60); salad.put("S", 90, 90);
        salad.put("Fe", 2.0, 2.0); salad.put("Mn", 0.55, 0.55); salad.put("B", 0.5, 0.5);
        salad.put("Zn", 0.06, 0.06); salad.put("Cu", 0.05, 0.05); salad.put("Mo", 0.05, 0.05);
        out.add(salad);

        Preset tomato = new Preset("Томат");
        tomato.put("N", 190, 150); tomato.put("P", 50, 60); tomato.put("K", 250, 350);
        tomato.put("Ca", 180, 140); tomato.put("Mg", 50, 45); tomato.put("S", 80, 70);
        tomato.put("Fe", 2.5, 2.5); tomato.put("Mn", 0.55, 0.55); tomato.put("B", 0.5, 0.5);
        tomato.put("Zn", 0.3, 0.3); tomato.put("Cu", 0.06, 0.06); tomato.put("Mo", 0.06, 0.06);
        out.add(tomato);

        Preset cucumber = new Preset("Огурец");
        cucumber.put("N", 200, 170); cucumber.put("P", 60, 60); cucumber.put("K", 240, 300);
        cucumber.put("Ca", 170, 140); cucumber.put("Mg", 55, 50); cucumber.put("S", 80, 75);
        cucumber.put("Fe", 2.5, 2.5); cucumber.put("Mn", 0.55, 0.55); cucumber.put("B", 0.5, 0.5);
        cucumber.put("Zn", 0.3, 0.3); cucumber.put("Cu", 0.06, 0.06); cucumber.put("Mo", 0.06, 0.06);
        out.add(cucumber);

        Preset pepper = new Preset("Перец");
        pepper.put("N", 180, 140); pepper.put("P", 45, 55); pepper.put("K", 230, 300);
        pepper.put("Ca", 150, 120); pepper.put("Mg", 45, 40); pepper.put("S", 75, 70);
        pepper.put("Fe", 2.5, 2.5); pepper.put("Mn", 0.55, 0.55); pepper.put("B", 0.5, 0.5);
        pepper.put("Zn", 0.3, 0.3); pepper.put("Cu", 0.06, 0.06); pepper.put("Mo", 0.06, 0.06);
        out.add(pepper);

        Preset strawberry = new Preset("Клубника");
        strawberry.put("N", 100, 80); strawberry.put("P", 40, 50); strawberry.put("K", 160, 200);
        strawberry.put("Ca", 100, 90); strawberry.put("Mg", 30, 30); strawberry.put("S", 50, 50);
        strawberry.put("Fe", 2.0, 2.0); strawberry.put("Mn", 0.5, 0.5); strawberry.put("B", 0.5, 0.5);
        strawberry.put("Zn", 0.06, 0.06); strawberry.put("Cu", 0.05, 0.05); strawberry.put("Mo", 0.05, 0.05);
        out.add(strawberry);

        Preset micro = new Preset("Микрозелень / рассада");
        micro.put("N", 160, 160); micro.put("P", 50, 50); micro.put("K", 180, 180);
        micro.put("Ca", 120, 120); micro.put("Mg", 45, 45); micro.put("S", 65, 65);
        micro.put("Fe", 2.0, 2.0); micro.put("Mn", 0.5, 0.5); micro.put("B", 0.5, 0.5);
        micro.put("Zn", 0.1, 0.1); micro.put("Cu", 0.05, 0.05); micro.put("Mo", 0.05, 0.05);
        out.add(micro);

        Preset cannabis = new Preset("Конопля");
        cannabis.put("N", 200, 100); cannabis.put("P", 60, 90); cannabis.put("K", 160, 250);
        cannabis.put("Ca", 120, 100); cannabis.put("Mg", 60, 50); cannabis.put("S", 65, 70);
        cannabis.put("Fe", 2.5, 2.5); cannabis.put("Mn", 0.6, 0.6); cannabis.put("B", 0.5, 0.5);
        cannabis.put("Zn", 0.25, 0.25); cannabis.put("Cu", 0.1, 0.1); cannabis.put("Mo", 0.06, 0.06);
        out.add(cannabis);

        return out;
    }
}
