package java.lang.invoke;
/** Только для компиляции: в android.jar этих методов нет, а D8 всё равно заменяет лямбды обычными классами. */
public class LambdaMetafactory {
    public static CallSite metafactory(MethodHandles.Lookup l, String n, MethodType a, MethodType b, MethodHandle c, MethodType d) { return null; }
    public static CallSite altMetafactory(MethodHandles.Lookup l, String n, MethodType a, Object... r) { return null; }
}
