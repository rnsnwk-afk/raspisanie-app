package kz.ras.app;
/** Проверяет файл той же программой, что и телефон. */
public class CheckSchool {
    public static void main(String[] a) throws Exception {
        School s = School.parse(new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(a[0])), "UTF-8"));
        System.out.println("Файл правильный: расписание №" + s.data + ", приложение " + s.appName + " (" + s.appCode + ")");
    }
}
