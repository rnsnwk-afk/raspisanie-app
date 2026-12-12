package kz.ras.app;

/** Запускается раньше любого экрана, виджета и службы: отсюда видны все вылеты. */
public class App extends android.app.Application {
    @Override public void onCreate() { super.onCreate(); Crash.install(this); }
}
