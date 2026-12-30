package ar.edu.utn.frc.siga.mailbox.internal;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

final class FakeImapServer implements AutoCloseable {

    private static final Pattern SECTION = Pattern.compile("BODY\\.PEEK\\[([^\\]]*)\\]");
    private static final Pattern LITERAL = Pattern.compile("\\{(\\d+)\\+?\\}$");

    final List<String> commands = new CopyOnWriteArrayList<>();
    private final Map<String, Box> boxes = new LinkedHashMap<>();
    private final String capabilities;
    private final ServerSocket socket = new ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"));

    static final class Box {
        final String attributes;
        final List<Mail> mails = new ArrayList<>();
        long nextUid = 100;

        Box(String attributes) {
            this.attributes = attributes;
        }
    }

    static final class Mail {
        final long uid;
        final Set<String> flags = new LinkedHashSet<>();
        final String from;
        final String to;
        final String subject;
        final String date;
        final String text;
        final String attachment;

        Mail(long uid, String from, String to, String subject, String date, String text, String attachment) {
            this.uid = uid;
            this.from = from;
            this.to = to;
            this.subject = subject;
            this.date = date;
            this.text = text;
            this.attachment = attachment;
        }

        Mail copy(long newUid) {
            Mail copy = new Mail(newUid, from, to, subject, date, text, attachment);
            copy.flags.addAll(flags);
            return copy;
        }
    }

    FakeImapServer(String capabilities) throws IOException {
        this.capabilities = capabilities;
        folder("INBOX", "\\HasNoChildren");
        Thread.ofVirtual().start(() -> {
            while (!socket.isClosed()) {
                try {
                    Socket client = socket.accept();
                    Thread.ofVirtual().start(() -> serve(client));
                } catch (IOException e) {
                    return;
                }
            }
        });
    }

    int port() {
        return socket.getLocalPort();
    }

    FakeImapServer folder(String name, String attributes) {
        boxes.put(name, new Box(attributes));
        return this;
    }

    Mail deliver(String folder, long uid, String from, String subject, String text) {
        return deliver(folder, uid, from, "casilla@frc.utn.edu.ar", subject, text, null);
    }

    Mail deliver(String folder, long uid, String from, String to, String subject, String text, String attachment) {
        Mail mail = new Mail(uid, from, to, subject, "09-Sep-2026 14:32:00 -0300", text, attachment);
        boxes.get(folder).mails.add(mail);
        return mail;
    }

    List<Long> uids(String folder) {
        return boxes.get(folder).mails.stream().map(mail -> mail.uid).toList();
    }

    List<String> subjects(String folder) {
        return boxes.get(folder).mails.stream().map(mail -> mail.subject).toList();
    }

    Set<String> folders() {
        return boxes.keySet();
    }

    private void serve(Socket client) {
        try (client) {
            InputStream in = client.getInputStream();
            OutputStream out = client.getOutputStream();
            Box[] selected = new Box[1];
            boolean[] readWrite = new boolean[1];
            write(out, "* OK listo");
            String line;
            while ((line = readCommand(in, out)) != null) {
                commands.add(line);
                String tag = line.substring(0, line.indexOf(' '));
                String status = answer(out, line.substring(tag.length() + 1), selected, readWrite);
                write(out, tag + " " + status);
            }
        } catch (IOException e) {
            return;
        }
    }

    private synchronized String answer(OutputStream out, String command, Box[] selected, boolean[] readWrite)
            throws IOException {
        String upper = command.toUpperCase(Locale.ROOT);
        if (upper.startsWith("CAPABILITY")) {
            write(out, "* CAPABILITY IMAP4rev1 " + capabilities);
        } else if (upper.startsWith("LIST")) {
            String wanted = unquote(command.substring(command.lastIndexOf(' ') + 1));
            for (Map.Entry<String, Box> box : boxes.entrySet()) {
                if (wanted.equals("*") || wanted.equals("%") || wanted.equals(box.getKey())) {
                    write(out, "* LIST (" + box.getValue().attributes + ") \"/\" \"" + box.getKey() + "\"");
                }
            }
        } else if (upper.startsWith("CREATE")) {
            folder(unquote(command.substring(7)), "\\HasNoChildren");
        } else if (upper.startsWith("SELECT") || upper.startsWith("EXAMINE")) {
            selected[0] = boxes.get(unquote(command.substring(command.indexOf(' ') + 1)));
            readWrite[0] = upper.startsWith("SELECT");
            if (selected[0] == null) {
                return "NO no existe";
            }
            write(out, "* " + selected[0].mails.size() + " EXISTS");
            write(out, "* 0 RECENT");
            write(out, "* FLAGS (\\Seen \\Deleted \\Flagged)");
            write(out, "* OK [PERMANENTFLAGS (\\Seen \\Deleted \\Flagged)] ok");
            write(out, "* OK [UIDVALIDITY 1] ok");
            write(out, "* OK [UIDNEXT " + selected[0].nextUid + "] ok");
            return readWrite[0] ? "OK [READ-WRITE] hecho" : "OK [READ-ONLY] hecho";
        } else if (upper.startsWith("CLOSE")) {
            if (readWrite[0]) {
                selected[0].mails.removeIf(mail -> mail.flags.contains("\\Deleted"));
            }
        } else if (upper.contains("SEARCH")) {
            search(out, command, selected[0], upper.startsWith("UID"));
        } else if (upper.contains("EXPUNGE")) {
            Set<Mail> only = upper.startsWith("UID") ? pick(selected[0], command.split(" ")[2], true)
                    : Set.copyOf(selected[0].mails);
            for (Mail mail : List.copyOf(selected[0].mails)) {
                if (only.contains(mail) && mail.flags.contains("\\Deleted")) {
                    write(out, "* " + (selected[0].mails.indexOf(mail) + 1) + " EXPUNGE");
                    selected[0].mails.remove(mail);
                }
            }
        } else if (upper.contains("STORE")) {
            store(out, command, selected[0], upper.startsWith("UID"));
        } else if (upper.contains("MOVE") || upper.contains("COPY")) {
            transfer(out, command, selected[0], upper.startsWith("UID"), upper.contains("MOVE"));
        } else if (upper.contains("FETCH")) {
            fetch(out, command, selected[0], upper.startsWith("UID"));
        }
        return "OK hecho";
    }

    private void search(OutputStream out, String command, Box box, boolean byUid) throws IOException {
        List<String> words = new ArrayList<>();
        Matcher body = Pattern.compile("(?:BODY|TEXT) (\"[^\"]*\"|\\S+)").matcher(command);
        while (body.find()) {
            words.add(unquote(body.group(1)).toLowerCase(Locale.ROOT));
        }
        String found = box.mails.stream()
                .filter(mail -> words.stream().allMatch(mail.text.toLowerCase(Locale.ROOT)::contains))
                .map(mail -> String.valueOf(byUid ? mail.uid : box.mails.indexOf(mail) + 1))
                .collect(Collectors.joining(" "));
        write(out, ("* SEARCH " + found).strip());
    }

    private void store(OutputStream out, String command, Box box, boolean byUid) throws IOException {
        String[] words = command.split(" ");
        int first = byUid ? 2 : 1;
        boolean add = words[first + 1].startsWith("+");
        List<String> flags = Arrays.asList(
                command.substring(command.indexOf('(') + 1, command.indexOf(')')).split(" "));
        for (Mail mail : pick(box, words[first], byUid)) {
            if (add) {
                mail.flags.addAll(flags);
            } else {
                flags.forEach(mail.flags::remove);
            }
            write(out, "* " + (box.mails.indexOf(mail) + 1) + " FETCH (FLAGS (" + String.join(" ", mail.flags) + "))");
        }
    }

    private void transfer(OutputStream out, String command, Box box, boolean byUid, boolean remove)
            throws IOException {
        String[] words = command.split(" ", byUid ? 4 : 3);
        Box target = boxes.get(unquote(words[byUid ? 3 : 2]));
        for (Mail mail : pick(box, words[byUid ? 2 : 1], byUid)) {
            target.mails.add(mail.copy(target.nextUid++));
            if (remove) {
                write(out, "* " + (box.mails.indexOf(mail) + 1) + " EXPUNGE");
                box.mails.remove(mail);
            }
        }
    }

    private void fetch(OutputStream out, String command, Box box, boolean byUid) throws IOException {
        String[] words = command.split(" ", byUid ? 4 : 3);
        String items = words[byUid ? 3 : 2];
        for (Mail mail : pick(box, words[byUid ? 2 : 1], byUid)) {
            List<String> parts = new ArrayList<>(List.of("UID " + mail.uid));
            if (items.contains("FLAGS")) {
                parts.add("FLAGS (" + String.join(" ", mail.flags) + ")");
            }
            if (items.contains("ENVELOPE")) {
                parts.add("INTERNALDATE \"" + mail.date + "\"");
                parts.add("RFC822.SIZE 400");
                parts.add("ENVELOPE (\"Wed, 9 Sep 2026 14:32:00 -0300\" \"" + mail.subject + "\" (" + address(mail.from)
                        + ") NIL NIL (" + address(mail.to) + ") NIL NIL NIL \"<m" + mail.uid + "@x>\")");
            }
            if (items.contains("BODYSTRUCTURE")) {
                parts.add("BODYSTRUCTURE " + structure(mail));
            }
            Matcher section = SECTION.matcher(items);
            while (section.find()) {
                String content = "2".equals(section.group(1)) ? "contenido" : mail.text;
                parts.add("BODY[" + section.group(1) + "] {" + content.getBytes(StandardCharsets.UTF_8).length + "}\r\n"
                        + content);
            }
            write(out, "* " + (box.mails.indexOf(mail) + 1) + " FETCH (" + String.join(" ", parts) + ")");
        }
    }

    private static String structure(Mail mail) {
        int size = mail.text.getBytes(StandardCharsets.UTF_8).length;
        String text = "(\"TEXT\" \"PLAIN\" (\"CHARSET\" \"UTF-8\") NIL NIL \"8BIT\" " + size + " 1 NIL NIL NIL NIL)";
        return mail.attachment == null ? text
                : "(" + text + "(\"APPLICATION\" \"PDF\" (\"NAME\" \"" + mail.attachment + "\") NIL NIL \"7BIT\" 9 NIL "
                + "(\"ATTACHMENT\" (\"FILENAME\" \"" + mail.attachment + "\")) NIL NIL) \"MIXED\" "
                + "(\"BOUNDARY\" \"x\") NIL NIL NIL)";
    }

    private static String address(String email) {
        return "(\"Graciela Montoya\" NIL \"" + email.substring(0, email.indexOf('@')) + "\" \""
                + email.substring(email.indexOf('@') + 1) + "\")";
    }

    private static Set<Mail> pick(Box box, String set, boolean byUid) {
        Set<Long> wanted = new TreeSet<>();
        for (String range : set.split(",")) {
            String[] ends = range.split(":");
            long last = ends[ends.length - 1].equals("*") ? 1000 : Long.parseLong(ends[ends.length - 1]);
            for (long i = Long.parseLong(ends[0]); i <= last; i++) {
                wanted.add(i);
            }
        }
        return box.mails.stream().filter(mail -> wanted.contains(byUid ? mail.uid : box.mails.indexOf(mail) + 1L))
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private static String unquote(String text) {
        return text.strip().replaceAll("^\"|\"$", "");
    }

    private static String readCommand(InputStream in, OutputStream out) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        int next;
        while ((next = in.read()) != -1) {
            if (next == '\r') {
                continue;
            }
            if (next != '\n') {
                line.write(next);
                continue;
            }
            String soFar = line.toString(StandardCharsets.UTF_8);
            Matcher literal = LITERAL.matcher(soFar);
            if (!literal.find()) {
                return soFar;
            }
            if (!soFar.endsWith("+}")) {
                write(out, "+ siga");
            }
            line.reset();
            line.write(soFar.substring(0, literal.start()).getBytes(StandardCharsets.UTF_8));
            line.write('"');
            line.write(in.readNBytes(Integer.parseInt(literal.group(1))));
            line.write('"');
        }
        return null;
    }

    private static void write(OutputStream out, String line) throws IOException {
        out.write((line + "\r\n").getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    @Override
    public void close() throws IOException {
        socket.close();
    }
}
