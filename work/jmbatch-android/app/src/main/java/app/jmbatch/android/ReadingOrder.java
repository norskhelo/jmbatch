package app.jmbatch.android;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Library title ordering. Keep the rules in sync with reading_order.py. */
final class ReadingOrder {
    static final String VARIANTS = "話巻後編終傳談錄兩聲記別冊節【】〜總総訂續來臨閑姦続結閒";
    static final String STANDARD = "话卷后编终传谈录两声记别册节[]~总总订续来临闲奸续结闲";
    private static final String SEP = " \t·._-—:/|。";
    static final Pattern TAG = Pattern.compile("\\[(?:[^\\[\\]]{0,64}[汉漢]化[^\\[\\]]{0,24}|中文|chinese|(?:中[国國]|ai)?翻[译譯訳]"
        + "|[无無]修正|dl版|同人[志誌]|ai generated|digital|全彩|买动漫|フルカラー"
        + "|ce家族社|(?:禁漫)?去[码碼]|decensored|colorized|カラー化|大更新|更新版|繁[体體]"
        + "|[^\\[\\]]{0,48}个人[无無]修(?:正)?|[^\\[\\]]{0,48}ai翻译)\\]"
        + "|\\[[^\\[\\]]{0,48}上色\\](?=\\s*\\[)"
        + "|\\((?:同人[志誌]|(?:c|例大祭)[0-9]{1,3}|フルカラー|オリジナル|全彩|成年コミック"
        + "|(?:comic|weekly|コミック) [^()]{1,80}|[^()]{1,32}project"
        + "|附 *第? *[0-9]+ *[话章回][^()]{0,24})\\)");
    private static final Pattern SERIES_SUFFIX = Pattern.compile("(?:系列|シリーズ|\\bseries)$");
    static final Pattern CREDIT = Pattern.compile("^\\[([^\\[\\]()]+?)(?: *\\(([^()\\[\\]]+)\\))?\\] *(?=\\S)");
    private static final Pattern CIRCLE = Pattern.compile("\\[[^\\[\\]()]{1,80}\\([^()\\[\\]]{1,80}\\)\\] *(?=[^\\s\\[])");
    private static final Pattern PIXIV = Pattern.compile("\\(pixiv *:? *[0-9]+\\)(?=\\])");
    private static final Pattern PARTICLE = Pattern.compile("(?<=[一-龥])ノ(?=[一-龥])");
    private static final Pattern FRAGMENT = Pattern.compile("^([^\\[\\]() ]{2,32})\\)\\] +(?=\\S)");
    private static final Pattern LEAFLET = Pattern.compile("(?:[0-9]{1,3} *p *)?リーフレット$");
    private static final Pattern INLINE = Pattern.compile("([^0-9\\s~][0-9]{1,3}) +([^0-9\\s].*)$");
    private static final Pattern BRACKET_LABEL = Pattern.compile("\\[([^\\[\\]]+)\\](?= *~)");
    private static final Pattern SUBTITLE = Pattern.compile("~([^~]+)~(?: *\\(([^()~]+)\\))?$");
    static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final Pattern SPACE = Pattern.compile("[\\s()\\[\\]「」『』]+");
    static final double[] PLAIN = {1, -1, 1, -1, 1, 0, 0};
    private static final String NUMBER = "[0-9]{1,8}(?:\\.[0-9]{1,6})?";
    private static final String ORDINAL = "(" + NUMBER + "|[零〇一二两三四五六七八九十百千]{1,9})";
    static final Pattern CHAPTER = Pattern.compile("(?:第 *)?" + ORDINAL + " *(?:话|章|回|集|节)$");
    static final Pattern VOLUME = Pattern.compile("(?:第 *)?" + ORDINAL + " *(?:卷|册)$|(?:\\bvol(?:ume)?)\\.? *(" + NUMBER + ")$");
    static final Pattern BARE = Pattern.compile("(?:第 *|# *|(?:\\bch(?:apter)?|\\bep)\\.? *)?(" + NUMBER + ")$");
    static final Map<String,Integer> PARTS = labels(
        "", "前编 前篇 上篇 上编 上卷 上", "中编 中篇 中卷 中", "后编 后篇 下篇 下编 下卷 下",
        "终编 终篇 完结篇", "续篇 续编 再临 再来");
    private static final Map<String,Integer> KINDS = labels(
        "序章 序幕 序篇 序言 楔子 引子 prologue プロローグ", "",
        "最终话 最终章 最终回 终章 终幕 尾声 大结局 end", "后记 后日谈 epilogue エピローグ",
        "番外篇 番外编 番外 外传 特别篇 特别编 闲话", "特典 附录",
        "总集篇 总集编 总集 合集 合订本 合订版 合本版 合本");
    static final Pattern PART = Pattern.compile("(" + String.join("|", PARTS.keySet()) + ")$");
    static final Pattern KIND = Pattern.compile("(" + String.join("|", KINDS.keySet()) + ")(?: *([0-9]{1,8}))?$");
    private static final Pattern SEASON = Pattern.compile("^(.+?)(?: *season *|(?<![a-z])s *| *第? *(?=[0-9]{1,3}季))([0-9]{1,3})季?(?![0-9])(.*)$");
    private static final Pattern POST = Pattern.compile("(?:第)?(?:完结)?后日谈 *(?:第 *)?([零〇一二两三四五六七八九十百千0-9]{1,8})[话章回]?(?=$|[ :(\\[—-])");
    private static final Pattern SPAN = Pattern.compile("(第 *|file *|ch\\.? *)?([0-9]{1,6}) *([-~–—至]) *([0-9]{1,6}) *([话章回集节]?)(?: *\\([^()]{1,80}\\))?$");
    private static final Pattern DASH = Pattern.compile("^(.+?)(?: *-| *[―—]+) *([^-―—]+?) *(?:[-―—]+|$)$");
    private static final Pattern SIDE = Pattern.compile(" +side *story(?: +|-|$)");
    private static final Pattern THEME = Pattern.compile(" +([^ ]{2,50}[编篇])$");
    private static final Pattern PART_END = Pattern.compile("(前[编篇]|中[编篇]|后[编篇]|终[编篇]|完结篇|[上下]篇)$");
    private static final Pattern SPINOFF = Pattern.compile(" +闲话(集)?(?:[ -].*)?$");
    private static final Pattern SEQUEL = Pattern.compile("(?:\\((再来|再临|续)\\)|(?<![继连手存延持陆后])(续))。?$");
    private static final Pattern INTEGRAL = Pattern.compile("\\(整合版(?:本)?\\)$");
    private static final Pattern PREVIEW = Pattern.compile(" *- *preview *-$");

    private static Map<String,Integer> labels(String... groups) {
        Map<String,Integer> map = new LinkedHashMap<>();
        for (int i=0; i<groups.length; i++)
            if (!groups[i].isEmpty()) for (String word:groups[i].split(" ")) map.put(word, i);
        return map;
    }

    static double number(String value) {
        if (value.charAt(0) <= '9') return Double.parseDouble(value);
        long total = 0, digit = 0;
        for (char c:value.toCharArray()) {
            int unit = c=='十' ? 10 : c=='百' ? 100 : c=='千' ? 1000 : 0;
            if (unit!=0) {
                total += (digit==0 ? 1 : digit)*unit;
                digit = 0;
            } else {
                int n = c=='〇' ? 0 : c=='两' ? 2 : "零一二三四五六七八九".indexOf(c);
                digit = digit*10+n;
            }
        }
        return total+digit;
    }

    static String subtitleKey(String value) {
        StringBuilder key = new StringBuilder();
        for (int i=0; i<value.length();) {
            int cp = value.codePointAt(i);
            if (Character.isLetterOrDigit(cp)) key.appendCodePoint(cp);
            i += Character.charCount(cp);
        }
        return key.toString();
    }

    static String trimEnd(String text, String separators) {
        int end = text.length();
        while (end>0 && separators.indexOf(text.charAt(end-1))>=0) end--;
        return text.substring(0,end);
    }

    static final class Parser {
        String author = "", circle = "", fragment = "";
        String translated = "", branch = "", alias = "";
        int season, span;
        String text;
        String subtitleText = "";
        Parser(String title) {
            String normalized = Normalizer.normalize(title, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
            for (int i=0; i<VARIANTS.length(); i++)
                normalized = normalized.replace(VARIANTS.charAt(i),STANDARD.charAt(i));
            normalized = PIXIV.matcher(normalized).replaceAll("");
            text = WHITESPACE.matcher(TAG.matcher(normalized).replaceAll(" ")).replaceAll(" ").trim();
            text = PARTICLE.matcher(text).replaceAll("の");
            // A localized name can precede [circle (author)] original title.
            int start = text.indexOf('[');
            Matcher explicit = CIRCLE.matcher(text);
            if (explicit.find() && start<explicit.start() && text.substring(0,explicit.start()).trim().endsWith("]"))
                start = explicit.start();
            Matcher credit = CREDIT.matcher(text.substring(Math.max(0,start)));
            if (start>=0 && credit.find()) {
                String name = credit.group(1).trim();
                int end = start + credit.end();
                if (start==0 || !(text.substring(0,start).contains(":") || "(~".indexOf(text.charAt(end))>=0
                        || PARTS.containsKey(name) || KIND.matcher(name).matches() || CHAPTER.matcher(name).matches()
                        || VOLUME.matcher(name).matches() || BARE.matcher(name).matches())) {
                    if (credit.group(2)!=null) circle = name;
                    author = "[" + credit.group(credit.group(2)==null ? 1 : 2).trim() + "] ";
                    translated = text.substring(0,start).trim();
                    text = text.substring(end);
                }
            } else {
                Matcher clipped = FRAGMENT.matcher(text);
                if (clipped.find()) {
                    fragment = clipped.group(1);
                    text = text.substring(clipped.end());
                }
            }
        }
        Key build(String title, String body, boolean enhance) {
            int sub = 0;
            if (enhance) {
                ReadingGrammar.Chapter chapter = ReadingGrammar.chapter(body);
                body = chapter.body;
                sub = chapter.part;
            }
            text = trimEnd(body,"| ");
            if (text.startsWith("[") && text.lastIndexOf('[')==0 && text.endsWith("]"))
                text = text.substring(1,text.length()-1).trim();
            text = BRACKET_LABEL.matcher(text).replaceAll(" $1");
            layout();
            // Only paired tildes enclose a subtitle. Keep ranges such as 2~4 intact.
            Matcher subtitle = SUBTITLE.matcher(text);
            if (subtitle.find() && subtitle.start()>0) {
                String head = text.substring(0,subtitle.start()).trim();
                if (CHAPTER.matcher(head).find() || BARE.matcher(head).find() || KIND.matcher(head).find()
                        || PART.matcher(head).find() || VOLUME.matcher(head).find()) {
                    text = head;
                    subtitleText = subtitleKey(subtitle.group(1));
                    for (int i=1; i<=2; i++) {
                        String label = subtitle.group(i);
                        if (label!=null && (PARTS.containsKey(label.trim()) || KIND.matcher(label.trim()).matches())) {
                            text += " "+label.trim();
                            subtitleText = "";
                        }
                    }
                }
            }
            text = SPACE.matcher(text).replaceAll(" ").trim();
            text = LEAFLET.matcher(text).replaceFirst(" 特典");
            int split = text.replace('—',':').indexOf(':');
            if (split>=0) {
                String left = text.substring(0,split).trim(), right = text.substring(split+1).trim();
                if (CHAPTER.matcher(left).find() || KIND.matcher(left).find() || PARTS.containsKey(left)) {
                    boolean label = PARTS.containsKey(right) || KIND.matcher(right).matches();
                    text = label ? left+" "+right : left;
                    subtitleText = label ? "" : subtitleKey(right);
                }
            }
            String trimmed = trimEnd(text,"-— ");
            if (trimmed.length()<text.length() && KIND.matcher(trimmed).find()) text = trimmed;
            Key key = parse(title);
            if (sub>0 && key.position[3]>=0) key.position[6]=sub;
            return key;
        }
        // Separate explicit branch and season labels before evaluating episode suffixes.
        void layout() {
            int colon = text.indexOf(':');
            if (colon>=0 && CHAPTER.matcher(text.substring(0,colon)).find()) return;
            Matcher post = POST.matcher(text);
            if (post.find()) {
                String root = text.substring(0,post.start());
                int sep = root.lastIndexOf("——");
                text = root.substring(sep<0 ? 0 : sep+2).trim()+" 后日谈 第"+post.group(1)+"话";
                return;
            }
            text = SEQUEL.matcher(text).replaceFirst(" $1$2");
            if (text.endsWith(" 续")) text += "篇";
            text = INTEGRAL.matcher(text).replaceFirst(" 总集篇");
            Matcher seasonLabel = SEASON.matcher(text);
            if (seasonLabel.matches() && Integer.parseInt(seasonLabel.group(2))>0) {
                season = Integer.parseInt(seasonLabel.group(2));
                Matcher localized = SEASON.matcher(translated);
                if (localized.matches() && Integer.parseInt(localized.group(2))==season)
                    alias = localized.group(1).trim();
                String tail = seasonLabel.group(3).trim();
                if (tail.startsWith(":")) tail = tail.substring(1).trim();
                text = seasonLabel.group(1).trim()+" 第"+seasonLabel.group(2)+"卷";
                Matcher chapter = CHAPTER.matcher(tail), bare = BARE.matcher(tail);
                if (tail.startsWith("追加") || tail.startsWith("预告") || tail.startsWith("番外") || tail.startsWith("特典"))
                    text += " 番外";
                else if (chapter.find()) text += " 第"+chapter.group(1)+"话";
                else if (bare.find()) text += " 第"+bare.group(1)+"话";
                else if (PARTS.containsKey(tail) || KINDS.containsKey(tail)) text += " "+tail;
                return;
            }
            Matcher range = SPAN.matcher(text);
            if (range.find() && Integer.parseInt(range.group(2))<=Integer.parseInt(range.group(4))) {
                String prefix = text.substring(0,range.start());
                boolean labeled = range.group(1)!=null || !range.group(5).isEmpty();
                if ((labeled || range.group(3).equals("-") && range.group(2).length()<=3 && (prefix.endsWith(" ") || prefix.endsWith("。")))
                        && (prefix.isEmpty() || !Character.isDigit(prefix.charAt(prefix.length()-1)))) {
                    span = Integer.parseInt(range.group(4));
                    text = prefix.trim()+" 第"+range.group(2)+"话";
                    return;
                }
            }
            if (colon>=0 && KIND.matcher(text.substring(0,colon)).find()) return;
            if (text.endsWith("[漫画版]") && text.contains("~")) {
                text = text.substring(0,text.indexOf('~')).trim();
                branch = "漫画版";
                return;
            }
            Matcher side = SIDE.matcher(text);
            if (side.find()) {
                branch = trimEnd(text.substring(side.end()).trim()," -");
                if (branch.startsWith("-")) branch = branch.substring(1).trim();
                text = text.substring(0,side.start())+" 番外";
                return;
            }
            Matcher extra = SPINOFF.matcher(text);
            if (extra.find()) {
                text = text.substring(0,extra.start())+(extra.group(1)==null ? " 闲话" : " 总集篇");
                return;
            }
            Matcher dash = DASH.matcher(PREVIEW.matcher(text).replaceFirst("-"));
            Matcher tilde = SUBTITLE.matcher(text), theme = THEME.matcher(text);
            String root, detail;
            if (dash.matches() && (text.endsWith("-") || text.endsWith("―") || text.endsWith("—") || text.contains("——"))) {
                root = dash.group(1).trim();
                detail = dash.group(2).trim();
                if (!text.contains(" -") && !text.contains("―") && !text.contains("—") && !PART_END.matcher(detail).find()) return;
            } else if (tilde.find() && tilde.start()>0 && (tilde.group(1).endsWith("篇") || tilde.group(1).endsWith("编"))) {
                root = text.substring(0,tilde.start()).trim();
                detail = tilde.group(1);
            } else if (!author.isEmpty() && theme.find()) {
                root = text.substring(0,theme.start());
                detail = theme.group(1);
            } else return;
            if (CHAPTER.matcher(root).find() || BARE.matcher(root).find() || VOLUME.matcher(root).find() || KIND.matcher(root).find()) return;
            if (PARTS.containsKey(detail) || KIND.matcher(detail).matches()) {
                text = root+" "+detail;
                return;
            }
            Matcher part = PART_END.matcher(detail);
            int split = part.find() ? part.start() : -1;
            String heading = split<0 ? detail : detail.substring(0,split).trim();
            Matcher chapter = CHAPTER.matcher(heading), bare = BARE.matcher(heading);
            if (chapter.find()) split = chapter.start();
            else if (bare.find()) split = bare.start();
            if (split>0) {
                text = root+" "+detail.substring(split);
                branch = detail.substring(0,split).trim();
            } else {
                text = root;
                branch = detail;
            }
        }
        Matcher take(Pattern pattern) {
            Matcher match = pattern.matcher(text);
            if (!match.find()) return null;
            int end = match.start();
            if (end>0) {
                char prev = text.charAt(end-1);
                if (pattern==PART || pattern==KIND) {
                    String word = match.group(1);
                    if ((word.length()==1 || word.charAt(0)<128) && (SEP+"》话章回集节卷册0123456789").indexOf(prev)<0)
                        return null;
                } else if (prev>='0' && prev<='9') return null;
            }
            text = trimEnd(text.substring(0,end),SEP);
            return match;
        }
        Key parse(String title) {
            Matcher part = take(PART);
            Matcher kind = take(KIND);
            Matcher chapter = take(CHAPTER);
            if (chapter==null && !VOLUME.matcher(text).find()) {
                chapter = take(BARE);
                if (chapter==null && !author.isEmpty() && kind==null && part==null) {
                    Matcher inline = INLINE.matcher(text);
                    if (inline.find() && inline.start()>0) {
                        text = text.substring(0,inline.end(1));
                        subtitleText = subtitleKey(inline.group(2));
                        chapter = take(BARE);
                    }
                }
            }
            if (chapter!=null && part==null) part = take(PART);
            Matcher before = chapter!=null && kind==null ? take(KIND) : null;
            Matcher volume = take(VOLUME);
            if (volume!=null && chapter==null && before==null && kind==null) kind = take(KIND);
            int stage = kind==null ? 1 : KINDS.get(kind.group(1));
            double extra = kind!=null && kind.group(2)!=null ? number(kind.group(2)) : 0;
            // 番外 第2话 numbers the extras. 第2话 番外 stays beside chapter 2.
            if (before!=null) {
                stage = KINDS.get(before.group(1));
                extra = number(chapter.group(1));
                chapter = null;
            }
            return new Key(title, author+trimEnd(text,SEP), this, new double[]{
                (volume==null && chapter==null) || stage==KINDS.get("总集篇") ? stage : 1,
                volume==null ? -1 : number(volume.group(volume.group(1)==null ? 2 : 1)),
                volume!=null && chapter==null ? stage : 1,
                chapter==null ? -1 : number(chapter.group(1)),
                chapter!=null ? stage : 1,
                span>0 ? span : extra, part==null ? 0 : PARTS.get(part.group(1))
            });
        }
    }

    static final class Key implements Comparable<Key> {
        final String[] natural;
        final String circle, fragment, author, alias, subtitle;
        final int season, span;
        String branch;
        int tier;
        String[] branchOrder;
        String base;
        final double[] position;
        String[] series;
        String group = "";
        String[] authorOrder;
        boolean last;
        Key(String title, String base, Parser parser, double[] position) {
            this.natural = NameSort.key(title);
            this.base = base;
            circle = parser.circle;
            fragment = parser.fragment;
            author = parser.author;
            alias = parser.alias;
            subtitle = parser.subtitleText;
            season = parser.season;
            span = parser.span;
            branch = parser.branch;
            this.position = position;
        }
        // Preserve the original title as the tie-breaker after temporary rewrites.
        Key(String title, Key order, double[] pos) {
            natural=NameSort.key(title);
            circle=fragment=author=alias=subtitle="";
            season=span=0;
            branch=base="";
            position=pos.clone();
            if (order!=null) {
                authorOrder=order.authorOrder;
                group=order.group;
                last=order.last;
                if (order.series!=null) {
                    series=order.series;
                    base=order.base;
                    tier=order.tier;
                    branch=order.branch;
                    branchOrder=order.branchOrder;
                }
            }
        }
        @Override public int compareTo(Key other) {
            String[] left = series==null ? natural : series, right = other.series==null ? other.natural : other.series;
            int c = NameSort.compare(authorOrder==null ? left : authorOrder,
                                     other.authorOrder==null ? right : other.authorOrder);
            if (c!=0) return c;
            c = group.compareTo(other.group);
            if (c!=0) return c;
            c = Boolean.compare(last,other.last);
            if (c!=0) return c;
            if (authorOrder!=null) c = NameSort.compare(left,right);
            if (c!=0) return c;
            if (series==null || other.series==null) return Boolean.compare(series!=null, other.series!=null);
            c = base.compareTo(other.base);
            if (c!=0) return c;
            c = Integer.compare(tier,other.tier);
            if (c!=0) return c;
            c = NameSort.compare(branchOrder,other.branchOrder);
            if (c!=0) return c;
            c = branch.compareTo(other.branch);
            if (c!=0) return c;
            for (int i=0; i<position.length; i++) {
                c = Double.compare(position[i], other.position[i]);
                if (c!=0) return c;
            }
            return NameSort.compare(natural, other.natural);
        }
    }

    static String credit(String base) {
        int end = base.indexOf("] ");
        return base.startsWith("[") && end>1 ? base.substring(0,end+2) : "";
    }

    static String seriesTitle(String base) {
        String name = base.substring(credit(base).length());
        return subtitleKey(SERIES_SUFFIX.matcher(name).replaceFirst(""));
    }

    private static String unique(Map<String,Set<String>> map,String name,String fallback) {
        Set<String> values = map.get(name);
        return values!=null && values.size()==1 ? values.iterator().next() : fallback;
    }

    private static boolean oneHanDifference(String a,String b) {
        int changes = 0;
        for (int i=0,j=0; i<a.length() && j<b.length();) {
            int x = a.codePointAt(i), y = b.codePointAt(j);
            if (x!=y && (++changes>1 || x<0x4e00 || x>0x9fff || y<0x4e00 || y>0x9fff)) return false;
            i += Character.charCount(x);
            j += Character.charCount(y);
        }
        return changes==1;
    }

    // Reconcile variants only when supported by other books in this view.
    private static void resolveSeries(Collection<Key> books) {
        Map<List<String>,Map<String,Set<Integer>>> parts = new HashMap<>();
        Map<String,Set<String>> links = new HashMap<>(), seasons = new HashMap<>(), translated = new HashMap<>();
        for (Key key:books) {
            if (key.author.isEmpty()) continue;
            String body = key.base.substring(key.author.length());
            int length = body.codePointCount(0,body.length()), part = (int)key.position[6];
            if (key.season>0) {
                if (key.position[2]==1)
                    seasons.computeIfAbsent(body+"\n"+key.season,k->new HashSet<>()).add(key.base);
                if (!key.alias.equals(body) && length>=2 && key.alias.endsWith(body))
                    translated.computeIfAbsent(key.author+key.alias,k->new HashSet<>()).add(key.base);
            }
            if (length>=6 && key.branch.codePointCount(0,key.branch.length())>=2 && part>=1 && part<=4)
                parts.computeIfAbsent(Arrays.asList(key.author,key.branch,String.valueOf(length)),k->new HashMap<>())
                     .computeIfAbsent(key.base,k->new HashSet<>()).add(part);
        }
        // A one-character spelling difference needs complementary parts of the same arc.
        for (Map<String,Set<Integer>> candidates:parts.values()) {
            if (candidates.size()!=2) continue;
            Iterator<String> pair = candidates.keySet().iterator();
            String a = pair.next(), b = pair.next();
            if (!oneHanDifference(a,b) || !Collections.disjoint(candidates.get(a),candidates.get(b))) continue;
            if (Collections.min(candidates.get(a))<Collections.min(candidates.get(b)))
                links.computeIfAbsent(b,k->new HashSet<>()).add(a);
            else links.computeIfAbsent(a,k->new HashSet<>()).add(b);
        }
        Set<String> roots = new HashSet<>();
        for (Key key:books) {
            if (key.season>0) {
                if (key.author.isEmpty() && key.position[2]==4)
                    key.base = unique(seasons,key.base+"\n"+key.season,key.base);
                key.base = unique(translated,key.base,key.base);
            }
            key.base = unique(links,key.base,key.base);
            String author = credit(key.base);
            int space = key.base.indexOf(' ',author.length());
            if (!author.isEmpty()) {
                if (space>=0) {
                    String parent = key.base.substring(0,space);
                    key.base = unique(links,parent,parent)+key.base.substring(space);
                }
                roots.add(key.base);
            }
        }
        // Require an actual parent for nested arcs or Japanese vowel marks used as dashes.
        Map<List<String>,Set<String>> nested = new HashMap<>();
        for (Key key:books) {
            String author = credit(key.base);
            if (author.isEmpty()) continue;
            String base = key.base;
            int split;
            if (!key.branch.isEmpty() || key.position[6]!=0) split = base.indexOf(' ',author.length());
            else if (base.endsWith("ー")) {
                base = base.substring(0,base.length()-1);
                split = base.indexOf('ー',author.length());
            } else continue;
            if (split>=0 && split+1<base.length() && roots.contains(base.substring(0,split))) {
                key.base = base.substring(0,split);
                key.branch = base.substring(split+1);
                if (key.position[3]>=0)
                    nested.computeIfAbsent(Arrays.asList(author,key.branch,String.valueOf(key.position[3])),k->new HashSet<>()).add(key.base);
            }
        }
        // A co-billed volume can name an arc only after the second title.
        if (!nested.isEmpty()) for (Key key:books) {
            int join = key.base.indexOf(" & "), colon = key.base.lastIndexOf(':');
            if (key.position[3]<0 || join<0 || colon<join+3 || key.author.isEmpty()) continue;
            String parent = key.author+key.base.substring(join+3,colon)+" ", branch = key.base.substring(colon+1);
            if (roots.contains(key.base.substring(0,join)) || branch.codePointCount(0,branch.length())<2) continue;
            Set<String> candidates = new HashSet<>();
            for (double n:new double[]{key.position[3]-1,key.position[3]+1})
                for (String b:nested.getOrDefault(Arrays.asList(key.author,branch,String.valueOf(n)),Collections.emptySet()))
                    if (parent.startsWith(b+" ")) candidates.add(b);
            if (candidates.size()==1) {
                key.base = candidates.iterator().next();
                key.branch = branch;
            }
        }
    }

    // Only visible, credited chapters can confirm shortened or changed credits.
    private static Map<String,String> alignEditions(Collection<Key> books, Map<String,Set<Double>> chapters,
                                                   Map<String,String> shared, Map<String,String[]> series) {
        Map<List<String>,Set<String>> circles = new HashMap<>();
        Map<String,Set<String>> byBase = new HashMap<>();
        Map<String,List<Key>> copies = new HashMap<>();
        Map<String,Set<String>> shortNames = new HashMap<>();
        for (Key key:books) {
            String author = credit(key.base);
            if (author.isEmpty() || key.position[3]<0 || key.position[4]!=1 || !chapters.containsKey(key.base)) continue;
            String body = key.base.substring(author.length());
            copies.computeIfAbsent(body,k->new ArrayList<>()).add(key);
            int dash = body.indexOf(" -");
            if (dash>=0)
                shortNames.computeIfAbsent(author+body.substring(0,dash),k->new HashSet<>()).add(key.base);
            if (!key.circle.isEmpty() && body.codePointCount(0,body.length())>=2 && key.position[1]<0) {
                circles.computeIfAbsent(Arrays.asList(key.circle,body),k->new HashSet<>()).add(key.base);
                byBase.computeIfAbsent(key.base,k->new HashSet<>()).add(key.circle);
            }
        }
        for (Key key:books) {
            Set<String> candidates;
            if (!key.fragment.isEmpty()) {
                candidates = new HashSet<>();
                for (Key other:copies.getOrDefault(key.base,Collections.emptyList())) {
                    if (Arrays.equals(key.position,other.position) && credit(other.base).endsWith(key.fragment+"] "))
                        candidates.add(other.base);
                }
                if (candidates.size()!=1) {
                    key.base = key.fragment+")] "+key.base;
                    System.arraycopy(PLAIN,0,key.position,0,PLAIN.length);
                    continue;
                }
            } else if (key.position[0]==KINDS.get("特典") && !chapters.containsKey(key.base)) {
                candidates = shortNames.getOrDefault(key.base,Collections.emptySet());
            } else if (Arrays.equals(key.position,PLAIN) && !series.containsKey(key.base) && key.base.endsWith("~")) {
                int tilde = key.base.indexOf('~');
                String candidate = key.base.substring(0,tilde).trim();
                String common = shared.get(candidate);
                if (common==null || common.isEmpty() || !common.equals(subtitleKey(key.base.substring(tilde+1)))) continue;
                candidates = Collections.singleton(candidate);
            } else continue;
            if (candidates.size()==1) {
                key.base = candidates.iterator().next();
                series.computeIfAbsent(key.base,NameSort::key);
            }
        }
        // One circle, identical title, disjoint runs with adjacent numbers.
        Map<String,String> aliases = new HashMap<>();
        for (Set<String> bases:circles.values()) {
            if (bases.size()!=2) continue;
            Iterator<String> pair = bases.iterator();
            String a = pair.next(), b = pair.next();
            if (byBase.get(a).size()!=1 || byBase.get(b).size()!=1) continue;
            Set<Double> left = chapters.get(a), right = chapters.get(b);
            if (left.size()<2 || right.size()<2 || !Collections.disjoint(left,right)) continue;
            for (double n:right) if (left.contains(n-1) || left.contains(n+1)) {
                if (Collections.min(left)<Collections.min(right)) aliases.put(b,a);
                else aliases.put(a,b);
                break;
            }
        }
        return aliases;
    }

    private static void compilations(Map<String,Key> parsed, Map<String,String[]> series,
                                     Collection<String> members) {
        int total = KINDS.get("总集篇");
        List<Key> compilations = new ArrayList<>();
        for (Key key:parsed.values()) if (key.position[0]==total) compilations.add(key);
        if (compilations.isEmpty()) return;
        Map<String,String> names = new HashMap<>();
        Map<String,Set<String>> byAuthor = new HashMap<>();
        for (Key key:parsed.values()) if (key.position[0]!=total) {
            names.computeIfAbsent(key.base,ReadingOrder::seriesTitle);
            byAuthor.computeIfAbsent(credit(key.base),k->new HashSet<>()).add(key.base);
        }
        // Include hidden members when testing whether a named folder has only one author.
        Set<String> authors = new HashSet<>();
        if (members!=null) for (String title:members) {
            Key key = parsed.get(title);
            authors.add(key==null ? new Parser(title).author : key.author);
            if (authors.size()>1) break;
        }
        Map<String,String[]> grouped = new HashMap<>();
        for (Key key:compilations) {
            if (names.containsKey(key.base)) continue;
            String author = credit(key.base), stem = seriesTitle(key.base);
            Set<String> candidates = author.isEmpty() ? names.keySet() :
                byAuthor.getOrDefault(author,Collections.emptySet());
            String match = null;
            int exact = 0, partial = 0;
            for (String base:candidates) {
                String name = names.get(base);
                if (!stem.isEmpty() && name.equals(stem)) {
                    match = base;
                    exact++;
                } else if (exact==0 && stem.codePointCount(0,stem.length())>=2 && name.codePointCount(0,name.length())>=2
                           && (name.contains(stem) || stem.contains(name))) {
                    match = base;
                    partial++;
                }
            }
            if (exact==1 || (exact==0 && partial==1)) {
                key.base = match;
                series.computeIfAbsent(match,NameSort::key);
            } else if (!author.isEmpty() && !candidates.isEmpty() &&
                       (members==null ? candidates.size()>1 : authors.size()==1 && authors.contains(author))) {
                key.last = true;
                grouped.computeIfAbsent(author,NameSort::key);
            }
        }
        // Leave unrelated authors and standalone compilations in their original name order.
        if (!grouped.isEmpty()) for (Key key:parsed.values()) {
            String author = credit(key.base);
            key.authorOrder = grouped.get(author);
            if (key.authorOrder!=null) key.group = author;
        }
    }

    static Comparator<String> comparator(Collection<String> titles) {
        return comparator(titles,null);
    }

    static Comparator<String> comparator(Collection<String> titles, Collection<String> members) {
        Map<String,Key> finalKeys = new ReadingR84().rank(titles,members);
        return (a,b) -> finalKeys.get(a).compareTo(finalKeys.get(b));
    }

    static Map<String,Key> rankSeries(Collection<String> titles, Collection<String> members) {
        Map<String,Key> parsed = new LinkedHashMap<>();
        Map<String,String> fixed = ReadingGrammar.fixedNumbers(titles);
        Map<String,Key> first = new HashMap<>();
        Map<String,String[]> series = new HashMap<>();
        Map<String,Set<Double>> chapters = new HashMap<>();
        Map<String,String> shared = new HashMap<>();
        for (String title:titles) {
            if (parsed.containsKey(title)) continue;
            Parser parser = new Parser(title);
            Key key = parser.build(title,fixed.getOrDefault(title,parser.text),true);
            parsed.put(title,key);
        }
        resolveSeries(parsed.values());
        ReadingGrammar.attach(parsed);
        for (Key key:parsed.values()) {
            if (!key.fragment.isEmpty()) continue; // Cannot establish a series by itself.
            Key existing = first.putIfAbsent(key.base, key);
            if (existing!=null && (!existing.branch.equals(key.branch) || !Arrays.equals(existing.position,key.position)
                    || Arrays.equals(key.position,PLAIN) && !credit(key.base).isEmpty() && !seriesTitle(key.base).isEmpty()))
                series.computeIfAbsent(key.base, NameSort::key);
            double chapter = key.position[3];
            if (chapter>=0 && key.position[4]==1 && key.branch.isEmpty() && key.span==0 && key.position[1]<0) {
                chapters.computeIfAbsent(key.base,k->new HashSet<>()).add(chapter);
                // Missing or conflicting subtitles cancel the inference for this series.
                shared.merge(key.base,key.subtitle,(a,b)->a.equals(b) ? a : "");
            }
        }
        Map<String,String> aliases = alignEditions(parsed.values(),chapters,shared,series);
        // "独立短篇名-系列名13番外" needs a matching author, title and chapter.
        for (Key key:parsed.values()) {
            if (key.position[4]!=KINDS.get("番外") || series.containsKey(key.base)) continue;
            int creditEnd = key.base.indexOf("] ")+2, dash = key.base.lastIndexOf('-');
            if (key.base.startsWith("[") && creditEnd>1 && dash>=creditEnd) {
                String candidate = key.base.substring(0,creditEnd)+key.base.substring(dash+1).trim();
                if (chapters.getOrDefault(candidate,Collections.emptySet()).contains(key.position[3])) {
                    key.base = candidate;
                    series.computeIfAbsent(candidate, NameSort::key);
                }
            }
        }
        for (Key key:parsed.values()) {
            // Only infer "[author] series subtitle" from distinct numbered peers.
            if (Arrays.equals(key.position,PLAIN) && !series.containsKey(key.base) && key.base.startsWith("[")) {
                int creditEnd = key.base.indexOf("] ")+2;
                int space = key.base.indexOf(' ',creditEnd);
                if (creditEnd>1 && space>creditEnd && key.base.codePointCount(creditEnd,space)>=2) {
                    String candidate = key.base.substring(0,space);
                    int count = chapters.getOrDefault(candidate,Collections.emptySet()).size();
                    if (count>=2) {
                        String other = subtitleKey(key.base.substring(space+1));
                        key.base = candidate;
                        String common = shared.get(candidate);
                        if (count>=3 && !common.isEmpty() && !other.isEmpty() && !common.equals(other))
                            key.position[0] = KINDS.get("番外");
                    }
                }
            }
        }
        compilations(parsed,series,members);
        for (Key key:parsed.values()) {
            key.base = aliases.getOrDefault(key.base,key.base);
            key.series = series.get(key.base);
            if (key.series==null && key.last) {
                key.series=key.natural;
                key.branch="";
            }
            key.tier = key.position[0]>=3 ? (int)key.position[0] : key.branch.isEmpty() ? 0 : 1;
            if (key.series!=null) key.branchOrder = NameSort.key(key.branch);
        }
        return parsed;
    }

    private ReadingOrder() {}
}
