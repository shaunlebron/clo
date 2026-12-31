(ns clo.check
  (:require [babashka.fs :as fs]
            [babashka.process :as p]
            [clojure.string :as str]
            [clo.compile :as compiler]
            [clo.checks.java :as java-tests]
            [clo.checks.scripts :as scripts]
            [clo.checks.swift :as swift]
            [clo.c :as c]
            [clo.common :as common]
            [clo.output :as output]
            [clo.operators :as operators]
            [clo.reader :as reader]
            [clo.spec :as spec]
            [clo.syntax :as syntax]
            [clo.toc :as toc]))

(defn file [name] (fs/file spec/root name))

(defn read-forms [text & [kind]]
  (compiler/read-forms text (or kind :c)))

(defn fails? [f]
  (try (f) false (catch clojure.lang.ExceptionInfo _ true)))

;;——————————————————————————————————————————————————————————————————————————————
;; Markdown examples and fragment emission
;;——————————————————————————————————————————————————————————————————————————————

(defn example-output [dialect {:keys [context text]}]
  (if-not context
    (compiler/compile-source dialect text)
    (let [id (:id dialect)
          forms (reader/read-forms (assoc compiler/dialects id dialect) text id)
          target (:target dialect)]
      (assert (= 1 (count forms)) "Expected a single form")
      (binding [compiler/*dialect* dialect
                c/*ctx* {:target target :native? (:native? dialect) :functions {} :declared #{}}]
        ((case context "expression" compiler/expr "statement" compiler/statement) (first forms))))))

(defn check-label [path dialect {:keys [line role context text] :as block}]
  (let [expected (if (= role "output")
                   (output/comment-line dialect role)
                   (str ";; " role (when context (str " " context))))
        [label body] (str/split text #"\n" 2)]
    (when-not (= label expected)
      (throw (ex-info (str path ":" (inc line) " Expected " expected ", got " label) block)))
    (assoc block :text (or body ""))))

(defn spec-tests [dir]
  (let [intro "# Example\n\n```clojure\n## Ignored\n```\n\n"
        body "## Form\n\n### Form\n"
        contents "## Table of Contents\n\n- [Form](#form)\n  - [Form](#form-1)\n\n"
        updated (toc/refresh (str intro body))]
    (assert (= updated (str intro contents body)))
    (assert (= updated (toc/refresh updated)))
    (assert (= intro (toc/refresh (str intro contents)))))
  (let [path (fs/file dir "example.md")]
    (spit path "```clojure\n(throw (Exception.))\n```")
    (assert (empty? (spec/blocks path)))
    (spit path "```clojure input\n;; input expression\n42\n```")
    (assert (fails? #(check-label path nil (first (spec/blocks path)))))
    (doseq [bad ["```clojure input\n42" "```clojure input typo\nx\n```"
                 "```clojure implementation\n42\n```" "```c output expression\n42\n```"]]
      (spit path bad)
      (assert (fails? #(spec/blocks path)) bad)))
  (doseq [stem (concat ["DESIGN"] compiler/language-names)]
    (let [path (if (= stem "DESIGN") (file "DESIGN.md") (compiler/language-file (str stem ".md")))
          dialect (case stem
                    ("DESIGN" "_common" "_c_types" "_scripts") (compiler/dialect :c)
                    "_shader" (compiler/dialect :glsl)
                    "_markup" (compiler/dialect :plist)
                    (compiler/load-language stem))
          examples (mapv #(check-label path dialect %) (filter #(#{"input" "output"} (:role %)) (spec/blocks path)))]
      (doseq [[input output] (partition-all 2 examples)]
        (let [where (str path ":" (:line input))]
          (assert (= ["input" "output"] [(:role input) (:role output)])
                  (str where " Expected an input/output pair"))
          (let [actual (try (example-output dialect input)
                            (catch Exception e
                              (throw (ex-info (str where " " (ex-message e)) input e))))]
            (assert (= (str/trim-newline (:text output)) (str/trim-newline actual))
                    (str where " Expected\n" (:text output) "Got\n" actual))))))))

(defn fragment-tests []
  (doseq [before ["" "\n" "\n\n"]
          after ["" "\n" "\n\n"]]
    (let [source (str "(decl [a = 1])\n" before "(defn square: int [x: int] (clo/infix \"*\" x x))\n" after "(decl [b = 2])")
          expected (str "int a = 1;\n" before "int square(int x) {\n  return (x * x);\n}\n" after "int b = 2;\n")]
      (assert (= expected (compiler/compile-source (compiler/dialect :c) source)))))
  (assert (= "int a = 1;\n\nint b;\nint c;\n"
             (compiler/compile-source (compiler/dialect :c) "(decl [a = 1])\n\n(decl [b c: int])")))
  (assert (= "let a = 1\n\nlet b = 2\nlet c = 3\n"
             (compiler/compile-source (compiler/load-language "swift")
                                      "(decl [a | let = 1])\n\n(decl [b | let = 2])\n(decl [c | let = 3])")))
  (let [source "(decl [a: int = 1])\n;; next declaration\n(decl [b = 2])\n  \n\n(decl [c = 3])"
        expected "int a = 1;\nint b = 2;\n\n\nint c = 3;\n"]
    (doseq [text [source (str/replace source "\n" "\r\n")]]
      (assert (= expected (compiler/compile-source (compiler/dialect :c) text)))
      (assert (= expected (compiler/emit :c (read-forms text :c) {})))))
  (let [spec (compiler/dialect :c)
        custom (-> spec
                   (assoc :id :other)
                   (assoc-in [:expressions 'plus] (common/binary "+"))
                   (assoc-in [:statements 'log] (fn [x] (str "print(" (compiler/expr x) ");"))))
        emit compiler/compile-source
        sample "(defn f: int [] (plus 1 #?(:c 2 :other 3)))"]
    (assert (str/includes? (emit custom sample) "return (1 + 3);"))
    (assert (str/includes? (emit spec sample) "return plus(1, 2);"))
    (assert (str/includes? (emit spec "(defn f: int [] (loop (recur 1)))")
                           "return loop(recur(1));"))
    (assert (str/includes? (emit custom "(defn f: void [] (log (plus 1 2)))") "print((1 + 2));"))
    (assert (str/includes? (emit spec "(defn f: int [] (get-in camera [->faces i .width]))")
                           "return camera->faces[i].width;"))
    (assert (str/includes? (emit spec "(defn f: int [] (cond ready (clo/-> x inc) :else 0))")
                           "return (ready ? inc(x) : 0);"))
    (doseq [bad ["(plus 1)" "(when true (run))" "(set! x 1)" "(get-in x [])"
                 "(get-in x i)" "(decl [x = (lookup)]) x" "(if ready x)"]]
      (assert (fails? #(emit custom (str "(defn f: int [] " bad ")"))) bad))))

;;——————————————————————————————————————————————————————————————————————————————
;; Fragments in native hosts
;;——————————————————————————————————————————————————————————————————————————————

(defn host-test [dir id prelude main command]
  (let [config (compiler/language-file (str (name id) ".clj"))
        d (compiler/load-language (name id))
        source (fs/file dir (str "main." (name id)))
        exe (fs/file dir "check")
        input (fs/file dir "functions.clo")
        choose (some (fn [{:keys [role text]}]
                       (when (and (= role "input") (re-find #"\(defn choose[: ]" text)) text))
                     (spec/blocks (file "DESIGN.md")))
        latitude "(defn blend-latitude: real [y: real, blend: real]
                    (decl [lat: real | #?(:c const :swift let) = (atan (sinh y))])
                    (mix lat y (max blend 0.0)))"]
    (assert choose)
    (spit input (str "(defn sum-squares: #?(:swift Int :c int) [n: #?(:swift Int :c int)]
                        (decl [total | #?(:swift var) = 0])
                        (dotimes [i n] (when (clo/infix \">\" i 0) (set! total (clo/infix \"+\" total (clo/infix \"*\" i i)))))
                        total)
                      (defn loop-total: #?(:swift Int :c int) []
                        (decl [total | #?(:swift var) = 0])
                        (dotimes [i 5 :when (clo/infix \"!=\" i 2)
                                  j 5 :while (clo/infix \"<\" j i)]
                          (set! total (clo/infix \"+\" total j 1)))
                        total)
                      (defn positive-root: #?(:swift Double :c double) [x: #?(:swift Double :c double)]
                        (sqrt (#?(:c fmax :swift max) x 0.0)))
                      (defn native-remainder: #?(:swift Int :c int) [] (clo/infix \"%\" -5 2))
                      (defn typed-division: #?(:swift Double :c double) [] (clo/infix \"/\" 5.0 2.0))
                      (defn native-xor: #?(:swift Int :c int) [] (^ 5 3))
" (-> choose
       (str/replace "[y: int]" "[y: int | #?(:swift let)]")
       (str/replace ": int" ": #?(:swift Int :c int)"))))
    (let [sample (:out (p/shell {:out :string :shutdown p/destroy}
                                "bb" "--config" (str (file "bb.edn")) "compile" (str config) (str input)))]
      (assert (str/includes? sample (if (= id :c) "fmax(" "max(")))
      (assert (str/includes? sample "return sqrt("))
      (spit source (str prelude "\n" sample (compiler/compile-source d latitude)
                        (compiler/compile-source d "(defn width: #?(:swift Int :c int) []
                                                    (set-in! camera [.faces (next-index) .width] 7)
                                                    (get-in camera [.faces 0 .width]))")
                        main)))
    (apply p/shell {:shutdown p/destroy} (concat command [(str source) "-o" (str exe)]))
    (p/shell {:shutdown p/destroy} (str exe))
    (println "Verified" (name id) "loops, reader conditionals and blend-latitude")))

(defn host-tests-fragments [dir]
  (host-test dir :c
    "#include <math.h>
     struct Face { int width; };
     struct Camera { struct Face faces[1]; } camera;
     int calls;
     int next_index(void) { ++calls; return 0; }
     typedef double real;
     #define max fmax
     double mix(double a, double b, double t) { return a + (b-a)*t; }"
    "int main(void) {
         return native_xor() != 6 || native_remainder() != -1 || typed_division() != 2.5 ||
                width() != 7 || calls != 1 || choose(2) != 4 || choose(-2) != 2 || sum_squares(4) != 14 ||
                loop_total() != 17 || sum_squares(-1) != 0 || positive_root(-1) != 0 ||
                fabs(blend_latitude(1, 0.5) - (atan(sinh(1.0)) + 1)/2) > 1e-12;
     }"
    ["clang" "-std=c11" "-Wall" "-Werror"])
  (host-test dir :swift
    "import Foundation
     struct Face { var width = 0 }
     struct Camera { var faces = [Face()] }
     var camera = Camera()
     var calls = 0
     func next_index() -> Int { calls += 1; return 0 }
     typealias real = Double
     func mix(_ a: real, _ b: real, _ t: real) -> real { a + (b-a)*t }"
    "precondition(native_xor() == 6 && native_remainder() == -1 && typed_division() == 2.5)
     precondition(width() == 7 && calls == 1)
     precondition(choose(x: 2) == 4 && choose(x: -2) == 2)
     precondition(loop_total() == 17)
     precondition(sum_squares(n: 4) == 14 && sum_squares(n: -1) == 0 && positive_root(x: -1) == 0)
     precondition(abs(blend_latitude(y: 1, blend: 0.5) - (atan(sinh(1.0)) + 1)/2) < 1e-12)"
    ["swiftc" "-warnings-as-errors" "-module-cache-path" (str (fs/path dir "cache"))]))

;;——————————————————————————————————————————————————————————————————————————————
;; File formats and modules
;;——————————————————————————————————————————————————————————————————————————————

(defn run [env & args]
  (apply p/shell {:shutdown p/destroy :extra-env env :out :string} (map str args)))

(defn replace! [source before after]
  (assert (str/includes? source before) (str "Missing reference: " before))
  (str/replace source before after))

(defn check-banner-migration [source output dir]
  (let [current (slurp output)]
    (spit output (replace! current "Generated by Clo" "Generated by Clothe"))
    (assert (fails? #(compiler/compile! source dir #{"--check"})))
    (compiler/compile! source dir #{})
    (assert (= current (slurp output)))))

(defn file-format-tests [dir]
  (let [source (fs/file dir "theme.css.clo")
        output (fs/file dir "theme.css")]
    (spit source "(ns theme.css {:outputs [:css]}) (@charset \"\\\"UTF-8\\\"\") (@layer theme)")
    (compiler/compile! source dir #{})
    (assert (= "@charset \"UTF-8\";\n/* Generated by Clo */\n@layer theme;\n" (slurp output)))
    (compiler/compile! source dir #{"--check"})
    (check-banner-migration source output dir))
  (let [source (fs/file dir "pass.glsl.clo")
        output (fs/file dir "pass.glsl")
        header (fs/file dir "pass.h.clo")
        compile-file #(compiler/compile! %1 dir #{} %2)]
    (spit source "(ns pass.glsl {:outputs [:glsl]}) ##(version 300 es) (decl [uv: \"in vec2\"])")
    (assert (fails? #(compile-file source {:guard "PASS_H"})))
    (spit output "#version 300 es\n// handwritten\n")
    (assert (fails? #(compile-file source {})))
    (assert (= "#version 300 es\n// handwritten\n" (slurp output)))
    (fs/delete output)
    (compile-file source {})
    (assert (= "#version 300 es\n// Generated by Clo\nin vec2 uv;\n" (slurp output)))
    (compiler/compile! source dir #{"--check"})
    (check-banner-migration source output dir)
    (spit header "(ns pass.h {:outputs [:h]}) (decl tick: int [])")
    (assert (fails? #(compile-file header {:guard "BAD-GUARD"})))
    (compile-file header {:guard "PASS_H"})
    (assert (= "/* Generated by Clo */\n#ifndef PASS_H\n#define PASS_H\nint tick(void);\n#endif\n"
               (slurp (fs/file dir "pass.h"))))
    (compile-file header {})
    (assert (= "// Generated by Clo\n#pragma once\nint tick(void);\n" (slurp (fs/file dir "pass.h"))))))

(def plist-header
  "[?xml {:version \"1.0\" :encoding \"UTF-8\"}]
   [!DOCTYPE plist PUBLIC \"-//Apple//DTD PLIST 1.0//EN\"
    \"http://www.apple.com/DTDs/PropertyList-1.0.dtd\"]\n")

(defn plist-source [body]
  (str plist-header "[plist {:version \"1.0\"} " body "]"))

(defn sibling-spacing-tests []
  (let [swift (compiler/load-language "swift")
        emit #(compiler/compile-source (if (= %1 :swift) swift (compiler/dialect %1)) %2)]
    (doseq [[languages source]
            [[[:c :cpp :m :mm :h :glsl :metal] "(defn f: void [] (a)| (b))"]
             [[:swift :js :lua :py] "(defn f [] (a)| (b))"]
             [[:java :cs] "(defclass A (f: void [] (a)| (b))| (g: void []))"]
             [[:css] "[@media print [a {:color \"red\"| :margin 1}]| [b {:color \"blue\"}]]"]
             [[:html] "[script (a)| (b)]| [p \"hello\"]"]
             [[:plist :mobileconfig] (plist-source "{:a [true| false| 1]| :b 2}")]]
            language languages
            n [0 1 2]]
      (let [separator (apply str (repeat (inc n) "\n"))
            code (emit language (str/replace source "|" separator))
            gaps (re-seq #"\n{2,}" code)]
        (assert (= gaps (when (pos? n) (repeat (count (re-seq #"\|" source)) separator)))
                (str language " " (pr-str code)))
        (assert (not (re-find #"(?m)^ +$" code)) code)))
    (assert (= "#if FAST\nvoid a(void);\n\nvoid b(void);\n#else\nvoid c(void);\n#endif\n"
               (emit :c "##(if FAST (do (decl a: void [])\n\n(decl b: void [])) (decl c: void []))")))
    (assert (= "int f(void) {\n  a();\n\n  return 1;\n}\n"
               (emit :c "(defn f: int [] (a)\n\n1)")))))

(defn plist-tests []
  (let [emit #(compiler/compile-source (compiler/dialect %1) %2)
        source (plist-source "{:com.example [true false 12 -1.5 \"<&>\"]}")
        xml (emit :plist source)]
    (assert (= xml (emit :mobileconfig source)))
    (doseq [part ["<key>com.example</key>" "<array>" "<true/>" "<false/>"
                  "<integer>12</integer>" "<real>-1.5</real>" "<string>&lt;&amp;&gt;</string>"]]
      (assert (str/includes? xml part) part))
    (doseq [[before after] [[plist-header ""] ["UTF-8" "UTF-16"] ["PUBLIC" "SYSTEM"]
                            ["PLIST 1.0" "PLIST 2.0"] ["apple.com" "example.org"]
                            ["[?xml" "[:?xml"] ["[!DOCTYPE" "[:!DOCTYPE"]
                            ["[plist" "[:plist"] ["[plist" "[other"] ["[plist {:version \"1.0\"}" "[plist {}"]]]
      (assert (fails? #(emit :plist (replace! source before after))) before))
    (doseq [bad ["" "1 2" "nil" ":word" "0xff" "{1 true}" "{:a 1 \"a\" 2}" "\"\\u0000\""]]
      (assert (fails? #(emit :plist (plist-source bad))) bad))
    (assert (fails? #(emit :plist (str source " []"))))
    (assert (fails? #(emit :html source)))
    (let [branches (str "#?@(:plist [" (plist-source "1") "] :mobileconfig ["
                        (plist-source "2") "] :js [(log)])")]
      (assert (= (emit :plist (plist-source "1")) (emit :plist branches)))
      (assert (= (emit :mobileconfig (plist-source "2")) (emit :mobileconfig branches)))
      (assert (= '[(log)] (read-forms branches :js))))))

(defn module-tests [dir]
  (let [source (fs/file dir "camera.clo")
        out (fs/path dir "generated")
        compile-file #(p/shell {:continue true :shutdown p/destroy :out :string :err :string}
                               "bb" "--config" (str (file "bb.edn")) "compile" (str %) (str out))
        invoke #(compile-file source)
        function "(defn half-angle: float [x: float] (clo/infix \"*\" x 0.5))"
        module (str "(ns flex.camera {:outputs [:h :c :cpp :m :mm :glsl :metal]})\n" function)]
    (doseq [bad [""
                 "(ns flex.camera {:outputs []})"
                 "(ns flex.camera {:outputs [:c :c]})"
                 "(ns flex.camera {:outputs [:unknown]})"
                 "(ns flex.camera {:outputs [:c]})"
                 "(ns flex.camera.c {:outputs [:c :glsl]})"]]
      (spit source (str bad "\n" function))
      (assert (not (zero? (:exit (invoke)))))
      (assert (not (fs/exists? out))))
    (let [single (fs/file dir "camera.c.clo")]
      (doseq [bad ["(ns flex.camera {:outputs [:c]})"
                   "(ns flex.camera.c {:outputs [:c] :fn-prefix \"bad\"})"
                   "(ns flex.camera.c {:outputs [:c]}) (decl [x: int | static]) (decl [x: float | static])"
                   "(ns flex.camera.c {:outputs [:c]}) (decl [x: int | static]) (defn g: int [x: int] x)"
                   "(ns flex.camera.cpp {:outputs [:c]})"
                   "(ns flex.camera.cpp {:outputs [:cpp]})"
                   "(ns flex.camera {:outputs [:c :glsl]})"]]
        (spit single (str bad "\n" function))
        (assert (not (zero? (:exit (compile-file single)))))
        (assert (not (fs/exists? out)))))
    (spit source module)
    (fs/create-dirs out)
    (let [existing (fs/file out "camera.glsl")]
      (spit existing "// handwritten")
      (assert (str/includes? (:err (invoke)) "Refusing to replace"))
      (assert (= "// handwritten" (slurp existing)))
      (assert (not (fs/exists? (fs/path out "camera.h"))))
      (fs/delete existing))
    (let [result (invoke)] (assert (zero? (:exit result)) (:err result)))
    (let [header (fs/file out "camera.h")
          current (slurp header)]
      (doseq [legacy ["tools/clothe/compile.clj" "tools/projection/compile.clj"]]
        (spit header (replace! current "Generated by Clo" (str "Generated by " legacy)))
        (assert (zero? (:exit (invoke))))
        (assert (= current (slurp header)))))
    (doseq [kind (keys compiler/dialects) :let [suffix (syntax/suffix kind)]]
      (let [single (fs/file dir (str "camera" suffix ".clo"))]
        (spit single (str "(ns flex.camera" suffix " {:outputs [" kind "]})\n"
                          (case kind
                            (:plist :mobileconfig) (plist-source "{:Name \"Example\"}")
                            :html "[!DOCTYPE html] [html [body [script (log 1)]]]"
                            :css "[body {:margin 0}]"
                            :kt "(defn half-angle: Float [x: Float] (return (clo/infix \"*\" x 0.5f)))"
                            :swift "(defn half-angle: Float [x: Float] (clo/infix \"*\" x 0.5))"
                            (:lua :py :js) "(defn half-angle [x] (clo/infix \"*\" x 0.5))"
                            (:java :cs) "(defclass Camera (HalfAngle: float [x: float] (return (clo/infix \"*\" x 0.5f))))"
                            function)))
        ;; The multi-output fixture above already generated the C-family files.
        (when (#{:lua :py :js :cs :java :kt :swift :css :html :plist :mobileconfig} kind) (assert (zero? (:exit (compile-file single)))))
        (check-banner-migration single (fs/file out (str "camera" suffix)) out)
        (let [result (compile-file single)]
          (assert (and (zero? (:exit result)) (empty? (:out result))) (select-keys result [:out :err])))))
    (doseq [ext ["c" "cpp" "m" "mm"]]
      (run {} "clang" "-Wall" "-Werror" "-c" (str (fs/path out (str "camera." ext)))
           "-o" (str (fs/path out (str ext ".o")))))
    (let [client (fs/file dir "client.c")]
      (spit client "#include \"generated/camera.h\"\nint main(void) {return half_angle(6.0) != 3.0;}\n")
      (run {} "cc" (str client) "-o" (str (fs/path dir "client")))
      (run {} (str (fs/path dir "client"))))
    (assert (str/includes? (slurp (fs/file out "camera.glsl")) "float half_angle(float x)"))
    (let [result (invoke)]
      (assert (and (zero? (:exit result)) (empty? (:out result)))))
    (println "Verified module output selection, native compilation and unchanged rebuilds")))

;;——————————————————————————————————————————————————————————————————————————————
;; Native blocks and member access
;;——————————————————————————————————————————————————————————————————————————————

(defn native-block-tests [dir]
  (let [src (fs/file dir "blocks.h.clo")
        out (fs/path dir "blocks")
        header (fs/file out "blocks.h")
        module "(ns flex.blocks.h {:outputs [:h]})\n"
        invoke (fn [& flags]
                 (apply p/shell {:continue true :shutdown p/destroy :out :string :err :string}
                        "bb" "--config" (str (file "bb.edn")) "compile" (concat flags [(str src) (str out)])))]
    (spit src (str module "(defn f: int [size: int]\n  (set! size)\n  size)"))
    (let [{:keys [exit err]} (invoke)]
      (assert (and (pos? exit) (str/includes? err "blocks.h.clo:3:3:")
                   (str/includes? err "Expected assignment target and value")
                   (str/includes? err "(set! size)\n  ^")
                   (not (fs/exists? header))) err))
    (spit src (str module
                   "(defn count-up: int [limit: int]
                      (decl [i = 0])
                      (decl [seen = 0])
                      (while (clo/infix \"<\" i limit)
                        (set! i (clo/infix \"+\" i 1))
                        (when (clo/infix \"<\" i 2) (continue))
                        (do (decl [step: int | const = 1]) (set! seen (clo/infix \"+\" seen step)))
                        (when (clo/infix \"<\" 4 seen) (break)))
                      (if (clo/infix \"<\" seen limit) seen limit))
                    (defn active-frame: bool [n: unsigned]
                      (clo/infix \"&&\" (clo/infix \">=\" n 12) (clo/infix \"<=\" n 20) (clo/infix \"!=\" n 16)))
                    (defn choose: int [n: int]
                      (decl [value = 0])
                      (case n
                        0 (set! value 1)
                        1, 4 (do (decl [x = 2]) (set! value x))
                        (set! value 3))
                      value)
                    (defn grid: int []
                      (decl [total: int = 0])
                      (dotimes [i 2 j 3 k 4]
                        (when (clo/infix \"<\" k 1) (continue))
                        (when (clo/infix \">\" k 2) (break))
                        (set! total (clo/infix \"+\" total 1))
                        (set! total (clo/infix \"+\" total k)))
                      total)
                    (defn twice: int [n: int]
                      (decl [x = 1])
                      (while (clo/infix \"<\" x n) (set! x (clo/infix \"*\" 2 x)))
                      x)"))
    (assert (pos? (:exit (invoke "--check"))))
    (assert (not (fs/exists? out)))
    (let [result (invoke "--debug")]
      (assert (zero? (:exit result)) (:err result)))
    (assert (not (str/includes? (slurp header) "#include")))
    (assert (str/includes? (slurp header) (str "#line 5 \"" src "\"")))
    (let [line (inc (count (take-while #(not (str/includes? % "dotimes")) (str/split-lines (slurp src)))))]
      (assert (= 3 (count (filter #(= % (str "#line " line " \"" src "\""))
                                  (str/split-lines (slurp header)))))))
    (assert (zero? (:exit (invoke "--debug" "--check"))))
    (let [original (slurp src)
          snapshot (slurp header)
          mtime (fs/last-modified-time header)]
      (assert (zero? (:exit (invoke "--debug"))))
      (assert (= mtime (fs/last-modified-time header)))
      (spit src (replace! original "step: int | const = 1" "step: int | const = 2"))
      (let [{:keys [exit err]} (invoke "--check" "--debug")]
        (assert (and (pos? exit) (str/includes? err "Stale") (= snapshot (slurp header))) err))
      (spit src original))
    (let [client (fs/file dir "blocks.c")]
      (spit client "#include <stdbool.h>\n#include \"blocks/blocks.h\"\nint main(void) {
          if (!active_frame(12) || active_frame(16) || active_frame(21)) return 1;
          return choose(0) != 1 || choose(1) != 2 || choose(4) != 2 || choose(2) != 3 ||
                 grid() != 30 || count_up(0) != 0 || count_up(3) != 2 || count_up(8) != 5 || twice(5) != 8;
        }")
      (doseq [lang ["c" "c++"]]
        (let [exe (str (fs/path dir (str "check-" lang)))]
          (run {} "clang" "-x" lang "-Wall" "-Werror" "-g" (str client) "-o" exe)
          (run {} exe))))))

(defn member-tests [dir]
  (let [source (fs/file dir "fields.h.clo")
        client (fs/file dir "fields.c")
        compile-body
        (fn [body]
          (spit source (str "(ns fields.h {:outputs [:h]})\n"
                            "(defn update-sample: int [p: (> sample struct *)]\n" body ")"))
          (let [module (compiler/read-module (slurp source))
                options {:standalone true :debug-file source}
                code (:code (first (compiler/compile-module module source options)))]
            (spit client (str "struct sample { struct { int last_ms; } pos; const int fixed; struct { int x; } points[2]; };\n"
                              "extern const int host_table[2][2], fixed_global;\n"
                              "extern int known(int); extern int (*handlers[])(int);\n"
                              "static int calls, indices;\n"
                              "int next_index(void) { ++indices; return 1; }\n"
                              "struct sample *fetch(struct sample *p) { ++calls; return p; }\n"
                              code "\nint main(void) { struct sample p = {{3}, 0, {{0},{0}}};"
                              " return update_sample(&p) != 4 || calls != 1 || indices != 1 || p.pos.last_ms != 4 || p.points[1].x != 4; }"))))]
    ;; The explicit selector forms must emit the same code as direct access.
    (compile-body "(decl [old: int = (get p->pos .last-ms)])
                   (set! p->pos .last-ms (clo/infix \"+\" old 1))
                   (set-in! (fetch p) [->points (next-index) .x] p->pos.last-ms)
                   (get-in p [->points 1 .x])")
    (let [explicit (slurp client)]
      (compile-body "(decl [old: int = p->pos.last-ms])
                     (set! p->pos.last-ms (clo/infix \"+\" old 1))
                     (set-in! (fetch p) [->points (next-index) .x] p->pos.last-ms)
                     (get-in p->points [1 .x])")
      (assert (= explicit (slurp client))))
    (doseq [lang ["c" "c++"]]
      (let [exe (str (fs/path dir "members"))]
        (run {} "clang" "-x" lang "-Wall" "-Werror" (str client) "-o" exe)
        (run {} exe)))
    ;; Native names, including references outside a block, are resolved by Clang.
    (doseq [bad ["missing" "(set! missing 1)\n0" "(set! fixed-global 1)\n0"
                 "(missing.update 1)" "(call handlers 0 missing)" "(known bad-argument)"
                 "(dotimes [i 1 j 2] (break)) j"
                 "(dotimes [i 1] (decl [sampled: int = 0])) sampled"
                 "(dotimes [i 2] (continue)) i"
                 "(if (clo/infix \"<\" 1 2) (decl [i: int = 1]) (decl [i: int = 2])) i"
                 "(while (clo/infix \"<\" 0 1) (decl [i: int = 0]) (break)) i"
                 "p->missing" "p.pos.last-ms" "(misspelled p)" "(fetch p p)" "(set! p->fixed 1)\n0"
                 "(get missing-table 0)" "(get-in host-table [0 1 2])"
                 "(set-in! host-table [0 1] 2)\n0"]]
      (compile-body bad)
      (doseq [lang ["c" "c++"]]
        (let [{:keys [exit err]} (p/shell {:continue true :err :string :shutdown p/destroy}
                                         "clang" "-x" lang "-fsyntax-only" (str client))]
          (assert (and (pos? exit) (str/includes? err "fields.h.clo:3:")) err))))))

;;——————————————————————————————————————————————————————————————————————————————
;; Native calls and declarations
;;——————————————————————————————————————————————————————————————————————————————

(defn native-call-tests [dir]
  (let [source (fs/file dir "calls.h.clo")
        client (fs/file dir "calls.c")
        header (fs/file dir "native.h")
        exe (str (fs/path dir "calls"))]
    ;; The target compiler owns the spelling. Clo still owns names and array bounds.
    (let [module (compiler/read-module
                   "(ns example.glsl {:outputs [:glsl]})
                    (decl [uv: \"in vec2\"])
                    (decl [colors: [\"uniform vec4\" 8]])
                    (decl [color: \"layout(location = 0) out highp vec4\"])
                    (defn tint: void [value: \"inout vec4\"]
                      (set! value (clo/infix \"*\" value uv.x)))
                    (defn main: void []
                      (set! color (get colors 0)))")
          code (:code (first (compiler/compile-module module "example.glsl.clo" {:standalone true})))]
      (spit (fs/file dir "interface.glsl") code)
      (doseq [line ["in vec2 uv;" "uniform vec4 colors[8];" "layout(location = 0) out highp vec4 color;"
                    "void tint(inout vec4 value)" "void main()" "color = colors[0];"]]
        (assert (str/includes? code line) code)))
    (let [code (compiler/emit :c (read-forms
                                   "(decl [table: [\"unsigned long\" 4]])
                                    (defn read-value: \"unsigned long\" [n: \"unsigned int\"]
                                      (decl [result: \"unsigned long\" = (get table n)])
                                      result)") {})]
      (spit client code)
      (doseq [lang ["c" "c++" "objective-c" "objective-c++"]]
        (run {} "clang" "-x" lang "-Werror" "-fsyntax-only" client)))
    ;; Header-defined inline variables share one address across translation units.
    (assert (= "namespace parts {\n#include \"mesh.h\"\n}\n"
               (compiler/emit :cpp (read-forms "(cpp/namespace parts ##(include \"mesh.h\"))") {})))
    (let [writer (fs/file dir "writer.cpp")
          module (compiler/read-module
                   "(ns example.h {:outputs [:h]})
                    (cpp/namespace shared
                      (decl [scale | inline = 1.0])
                      (defn store: void | static inline [x: double] (set! scale x)))")]
      (spit header (:code (first (compiler/compile-module module "example.h.clo" {:standalone true}))))
      (spit writer "#include \"native.h\"\nvoid update() { shared::store(3.5); }")
      (spit client "#include \"native.h\"\nvoid update();
int main() { update(); return shared::scale != 3.5; }")
      (run {} "clang++" "-std=c++17" "-x" "c++" (str writer) (str client) "-o" exe)
      (run {} exe))
    ;; Verify that standalone types and named declarators preserve reference identity.
    (let [code (compiler/compile-source (compiler/dialect :cpp)
                 "(decl borrow: Item& [value: Item&])
                  (defn borrow: (& Item) [value: Item&] (cast value : Item&))
                  (typedef Alias: Item&)
                  (using Read: (> Item const &))
                  (using Borrow: (* (fn: Item& [Item&])))
                  (using Boxed: <Box Item&>)
                  (defstruct Holder [value: Item&, callbacks: [(* (fn: Item& [Item&])) 2]])
                  (decl [shared: Item& | extern])
                  (defn first: Item& [holder: Holder&]
                    (decl [ref: Item& = holder.value])
                    ref)
                  (defn select-row: (& [Item 2]) [row: (& [Item 2])] row)")]
      (spit client (str "#include <type_traits>
struct Item {};
template<class T> struct Box {};
" code "
static_assert(std::is_same_v<Alias, Item&>);
static_assert(std::is_same_v<Read, const Item&>);
static_assert(std::is_same_v<Borrow, Item& (*)(Item&)>);
static_assert(std::is_same_v<Boxed, Box<Item&>>);
static_assert(std::is_same_v<decltype(shared), Item&>);
int main() {
  Item items[2];
  Holder holder{items[0], {borrow, borrow}};
  return &holder.callbacks[0](first(holder)) != &select_row(items)[0];
}"))
      (run {} "clang++" "-std=c++17" "-x" "c++" "-Wall" "-Werror" (str client) "-o" exe)
      (run {} exe))
    ;; Compare both type spellings and ask C++ to verify the resulting
    ;; declarators independently. Expression threading still adds one.
    (let [emit #(compiler/emit :cpp (read-forms %) {})
          fields ["(> float * const [2])" "(> float const * [2])"
                  "(> float [4 2] *)" "(> char const **)" "(> (fn: void [int]) *)"
                  "(> (std::vector int) *)" "(> Item const *)"]
          nested ["[(const (* float)) 2]" "[(* (const float)) 2]"
                  "(* [float 4 2])" "(** (const char))" "(* (fn: void [int]))"
                  "(* (std::vector int))" "(* (const Item))"]
          record #(str "(defstruct Test [" (str/join ", " (map (fn [n t] (str n " : " t))
                                                               '[fixed values rows names cb items item] %)) "])")
          code (emit (record fields))]
      (assert (= code (emit (record nested))))
      (assert (= code (emit (record (assoc fields 0 "(> float* const [2])")))))
      (assert (= (emit "(defstruct Test [a: [float* 2], b: (* float*), c: (const int*)])")
                 (emit "(defstruct Test [a: [(* float) 2], b: float**, c: (const (* int))])")))
      (assert (= (emit "(using Factory: (* (fn: void* [int* char**])))")
                 (emit "(using Factory: (* (fn: (* void) [(* int) (** char)])))")))
      (assert (= (emit "(defn borrow: float* [v: View&, p: float*] p)")
                 (emit "(defn borrow: (* float) [v: (& View), p: (* float)] p)")))
      (assert (= (emit "(defn rows: char** [p: char***] *p)")
                 (emit "(defn rows: (** char) [p: (*** char)] *p)")))
      (assert (= (emit "(defstruct Slots [values: (> void** [2])])")
                 (emit "(defstruct Slots [values: [(** void) 2]])")))
      (spit client (str "#include <type_traits>
#include <vector>
using Item = int;
" code (emit "(defstruct Table [items: [Item* 8], row: (* [Item 8])])
              (using Factory: (* (fn: void* [int* char**])))") "
static_assert(std::is_same_v<decltype(Table::items), Item *[8]>);
static_assert(std::is_same_v<decltype(Table::row), Item (*)[8]>);
static_assert(std::is_same_v<Factory, void *(*)(int *, char **)>);
static_assert(std::is_same_v<decltype(Test::fixed), float *const[2]>);
static_assert(std::is_same_v<decltype(Test::values), const float *[2]>);
static_assert(std::is_same_v<decltype(Test::rows), float (*)[4][2]>);
static_assert(std::is_same_v<decltype(Test::names), const char **>);
static_assert(std::is_same_v<decltype(Test::cb), void (*)(int)>);
static_assert(std::is_same_v<decltype(Test::items), std::vector<int> *>);
static_assert(std::is_same_v<decltype(Test::item), const Item *>);
" (emit "(defn step: int [p: (> int const *)] (clo/infix \"+\" (get p 0) 1))
         (defn main: int []
           (decl [xs: (> int const [2]) = [1 2]])
           (if (clo/infix \">\" (step (cast xs : (> int const *))) 1) 0 1))")))
      (run {} "clang++" "-x" "c++" "-std=c++17" "-Wall" "-Werror" (str client) "-o" exe)
      (run {} exe))
    ;; Qualify the chosen type layer. Clang checks the emitted declarators.
    (let [emit #(compiler/emit :cpp (read-forms %) {})
          code (emit "(typedef Count: unsigned)
                      (decl [limit: (const Count) | static = 7])
                      (decl [samples: (const [Count 2]) | extern])
                      (defstruct Slots [fixed: (> Count * const),
                                        input: (> Count const *),
                                        row: (> Count [2] * const),
                                        cb: (> (fn: int []) * const)])
                      (defn copy: Count [source: (> (std::vector Count) const &)]
                        (decl [n: (const Count) = (get source 0)])
                        (decl [m: Count | const = n]) m)")]
      (assert (= (emit "(decl [limit: Count | static const = 7])")
                 (emit "(decl [limit: (const Count) | static = 7])")))
      (assert (= (emit "(decl [samples: [(const Count) 2] | extern])")
                 (emit "(decl [samples: (const [Count 2]) | extern])")))
      (let [locals (emit "(defn f: void [] (decl [a: [(const int) 3]]) (decl [i: (const int)]))")]
        (assert (str/includes? locals "const int a[3];"))
        (assert (str/includes? locals "const int i;")))
      (doseq [target [:glsl :metal]]
        (let [forms (read-forms "(defn f: float [x: float] (decl [y: (const float) = x]) y)")]
          (assert (str/includes? (compiler/emit target forms {}) "const float y = x;"))))
      (spit client (str "#include <type_traits>
#include <vector>
" code "
static_assert(std::is_same_v<decltype(limit), const Count>);
static_assert(std::is_same_v<decltype(samples), const Count[2]>);
static_assert(std::is_same_v<decltype(Slots::fixed), Count *const>);
static_assert(std::is_same_v<decltype(Slots::input), const Count *>);
static_assert(std::is_same_v<decltype(Slots::row), Count (*const)[2]>);
static_assert(std::is_same_v<decltype(Slots::cb), int (*const)()>);
int main() { return copy({limit}) != 7; }"))
      (run {} "clang++" "-x" "c++" "-std=c++17" "-Wall" "-Werror" (str client) "-o" exe)
      (run {} exe))
    ;; The Win64 code has no SDK headers. Clang checks the import and
    ;; wide literal while the preprocessor chooses the active header.
    (let [forms (read-forms
                  "##(include :<> \"stdint.h\")
                   (decl loadData: int | (__declspec dllimport) [name: (* (const uint16_t))])
                   ##(if SKIP
                       ##(include \"missing.h\")
                       ##(when ACTIVE ##(include \"path.h\")))
                   (defn readData: int [] (loadData L\"flex.dat\"))")
          code (compiler/emit :c forms {:include-paths {"path.h" "config.h"}})]
      (assert (str/includes? code "__declspec(dllimport) int loadData"))
      (assert (str/includes? code "L\"flex.dat\""))
      (spit (fs/file dir "config.h") "#define LOADED 1\n")
      (spit client (str code "\n#ifndef LOADED\n#error missing config\n#endif\n"))
      (run {} "clang" "-target" "x86_64-pc-windows-msvc" "-DACTIVE=1" "-ffreestanding"
           "-Werror" "-fsyntax-only" (str client)))
    ;; The Unity interface ID spans the full unsigned range.
    (let [forms (read-forms
                  "(defn main: int []
                     (decl [high = 0x992C8EAEA95811E5ULL])
                     (verify high 18446744073709551615ULL))")
          code (compiler/emit :c forms {})]
      (assert (str/includes? code "unsigned long long high = 0x992C8EAEA95811E5ULL;"))
      (spit client (str "#include <stdint.h>
static int verify(uint64_t high, uint64_t mask) {
    return high != UINT64_C(0x992C8EAEA95811E5) || mask != UINT64_MAX;
}
" code))
      (run {} "clang" "-std=c99" "-Werror" (str client) "-o" exe)
      (run {} exe))
    ;; Source stores the camera for the current render thread.
    (let [forms (read-forms
                  "(decl [current: int | static _Thread_local])
                   (defn advance: int []
                     (set! current (clo/infix \"+\" current 1))
                     current)")
          code (compiler/emit :c forms {})]
      (assert (str/includes? code "static _Thread_local int current;"))
      (spit client (str "#include <pthread.h>\n#include <assert.h>\n" code "
static void *worker(void *unused) { assert(advance() == 1); return NULL; }
int main(void) {
    pthread_t t;
    assert(advance() == 1);
    assert(!pthread_create(&t, NULL, worker, NULL));
    assert(!pthread_join(t, NULL));
    return advance() != 2;
}
"))
      (run {} "clang" "-std=c11" "-pthread" "-Wall" "-Werror" (str client) "-o" exe)
      (run {} exe))
    ;; Local and search-path headers can have the same basename.
    (let [headers (fs/create-dirs (fs/path dir "headers"))
          forms (read-forms
                  "##(include \"choice.h\")
                   ##(include :<> \"choice.h\" :refer [SYSTEM_VALUE])
                   (defn main: int []
                     (if (clo/infix \"&&\" (clo/infix \"<\" LOCAL_VALUE 2) (clo/infix \">\" SYSTEM_VALUE 2)) 0 1))")
          code (compiler/emit :c forms {:include-paths {"choice.h" "local.h"}})]
      (spit (fs/file dir "local.h") "#define LOCAL_VALUE 1\n")
      (spit (fs/file dir "choice.h") "#error shadowed system header\n")
      (spit (fs/file headers "choice.h") "#define SYSTEM_VALUE 3\n")
      (spit client code)
      (run {} "clang" "-I" (str headers) (str client) "-o" exe)
      (run {} exe))
    ;; Repeated imports must work even for headers without guards.
    (let [forms (read-forms
                  "##(import \"choice.h\")
                   ##(import \"choice.h\")
                   ##(import :<> \"once.h\" :refer [Once])
                   ##(import :<> \"once.h\")
                   (defn size: int [] 1)")
          code (compiler/emit :c forms {:include-paths {"choice.h" "local.h" "once.h" "wrong.h"}})]
      (assert (str/includes? code "#import \"local.h\""))
      (assert (str/includes? code "#import <once.h>"))
      (spit (fs/file dir "local.h") "struct Local { int x; };\n")
      (spit (fs/file dir "headers" "once.h") "struct Once { int x; };\n")
      (spit client code)
      (doseq [lang ["objective-c" "objective-c++"]]
        (run {} "clang" "-x" lang "-I" (str (fs/path dir "headers")) "-fsyntax-only" (str client))))
    (spit header "#define OFFSET 2
static int count;
static const unsigned short sample_table[1][2] = {{0, 2}};
static int results[1];
static int next_value(void) { return ++count; }
static int active(void) { return count == 1; }
static void increment(int x) { count += x; }
static int current(void) { return count; }
struct callbacks { void (*update)(int); int (*read_count)(void); };
struct options { struct callbacks *hooks; void (*complete)(int); };
static struct callbacks items[] = {{increment, current}};
static struct callbacks *host_hooks = items;
static void (*handlers[])(int) = {increment};
static int receivers, indices, arguments;
static struct callbacks *fetch(void) { ++receivers; return items; }
static int next_index(void) { ++indices; return 0; }
static int argument(void) { ++arguments; return 16; }")
    (spit source "(ns calls.h {:outputs [:h]})
##(include :<> \"math.h\")
##(include \"native.h\")
(defn update-camera: void [i: int] (increment i))
(defn shadow: int [count: int] count)
(defn globals: int []
  (set! count 1)
  (host-hooks->update count)
  (call handlers 0 count)
  (clo/infix \"+\" (shadow 3) count))
(defn run-test: int []
  (decl [distance: float = (sqrtf 9f)])
  (decl [first: int = (next-value)])
  (when (clo/infix \"&&\" (active) (clo/infix \"==\" first 1)) (update-camera (clo/infix \"+\" first OFFSET)))
  (increment (cast distance : int))
  (set! results 0 (get-in sample-table [0 1]))
  (clo/infix \"+\" (current) (get results 0)))
(defn callbacks: int [options: (struct options), cam: (> callbacks struct *)]
  (options.complete 1)
  (cam->update 2)
  (call handlers (next-index) 4)
  (call-in items [0 .update] 8)
  (call-in (fetch) [(next-index) .update] (argument))
  (call (fetch) ->update 32)
  (decl [before: int = (options.hooks->read-count)])
  (clo/infix \"+\" before (call-in items [0 .read-count]) (call (fetch) ->read-count)))")
    (run {} "bb" "--config" (str (file "bb.edn")) "compile" (str source) dir)
    (assert (= 1 (count (re-seq #"#include <math\.h>" (slurp (fs/file dir "calls.h"))))))
    (spit client "#include \"calls.h\"
int main(void) {
  struct options options = {items, increment};
  if (run_test() != 9) return 1;
  if (globals() != 7 || count != 4) return 3;
  count = 0;
  if (callbacks(options, items) != 3 * 63) return 2;
  return receivers != 3 || indices != 2 || arguments != 1;
}")
    (doseq [lang ["c" "c++" "objective-c" "objective-c++"]]
      (run {} "clang" "-x" lang "-Wall" "-Werror" (str client) "-o" exe)
      (run {} exe))
    (let [forms (read-forms
                  "(using Rows: (std::array Row 2))
                   (using Samples: (std::vector (* (const Sample))))
                   (using Item: Samples::value_type)
                   (using Adjust: (* (fn: int [int])))
                   (decl [slots: [(std::unique_ptr Sample) 2] | static])
                   (decl [pairs: [<std::array <Box int> 2> 3] | static])
                   (defn store: int [i: int]
                     (decl [slot: (& (std::unique_ptr Sample)) = (get slots i)])
                     (slot.reset (cpp/new Sample))
                     (decl [items: Samples])
                     (items.insert (items.end) (init [(slot.get)] : (std::initializer_list Item)))
                     (set-in! pairs [0 i ._data] (get-in items [0 ->count]))
                     (get-in pairs [0 i ._data]))
                   (defn limit: int [value: int] (<std::clamp int> value 2 64))
                   (defn apply-limit: void [state: (& Status)]
                     (decl [value: Sample])
                     (sample-api::set-value (limit value.count))
                     (set! state.result (sample-api::result)))
                   (defn write-first: void [rows: (& Rows)]
                     (decl [row: (& Row) = (get rows 0)])
                     (set! row.count 7))
                   (defn read-first: int [rows: (& (const Rows))]
                     (get-in rows [0 .count]))
                   (defn add-values: int [rows: (& (const Rows))]
                     (decl [sum = 0])
                     (doseq [row: (& (const Row)), rows
                             value: int, (row.items)]
                       (when (clo/infix \"==\" value 0) (continue))
                       (set! sum (clo/infix \"+\" sum value)))
                     sum)
                   (defn result: int []
                     (decl [state: Status])
                     (apply-limit state)
                     state.result)" :cpp)]
      (spit client (str "#include <algorithm>
#include <array>
#include <memory>
#include <vector>
template<class T> struct Box { T _data; };
namespace sample_api {
  int v;
  void set_value(int i) { v=i; }
  int result() { return v; }
}
struct Status { int result; };
struct Sample { int count = 65; };
static int calls;
struct Row {
  int count = 0;
  std::array<int,3> items() const { ++calls; return {1,0,2}; }
};
"
                        (compiler/emit :cpp forms {})
                        "int main() {
  Rows rows{};
  write_first(rows);
  Adjust adjust = limit;
  return adjust(99) != 64 || store(1) != 65 || read_first(rows) != 7 || result() != 64 || add_values(Rows{}) != 6 || calls != 2;
}"))
      (run {} "clang++" "-x" "c++" "-std=c++17" "-Wall" "-Werror" (str client) "-o" exe)
      (run {} exe))
    (let [forms (read-forms
                  "(decl [total: int | static])
                   (defn probe: int [offset: int]
                     (run-now
                       (fn: void []
                         (when (clo/infix \"<\" offset 0) (return))
                         (set! total
                           (transform (fn: int [n: int] (clo/infix \"+\" n offset))))))
                     total)")
          code (compiler/emit :m forms {})]
      (spit client (str "static void run_now(void (^action)(void)) { action(); }
static int transform(int (^f)(int)) { return f(3); }
" code "
int main(void) { return probe(4) != 7 || probe(-1) != 7; }
"))
      (doseq [lang ["objective-c" "objective-c++"]]
        (run {} "clang" "-x" lang "-fblocks" "-Wall" "-Werror" (str client) "-o" exe)
        (run {} exe)))
    (let [forms (read-forms
                  "(defn snapshot: auto [x: int&]
                     (decl [diff: auto = (fnc: int [&x, saved = x] [] (clo/infix \"-\" x saved))])
                     diff)" :cpp)
          code (compiler/emit :cpp forms {})]
      (assert (str/includes? code "  auto diff = [&x, saved = x]() -> int {\n    return (x - saved);\n  };"))
      (spit client (str code
                        "int main() { int x = 3; auto diff = snapshot(x); x = 8; return diff() != 5; }"))
      (run {} "clang++" "-x" "c++" "-std=c++17" "-Wall" "-Werror" (str client) "-o" exe)
      (run {} exe))
    (let [forms (read-forms
                  "(defn make-point: Point [x: int] (when (clo/infix \"==\" x 0) (return [])) [x 2])
                   (defn total: int [p: Point] (clo/infix \"+\" p.x p.y))
                   (defn probe: int []
                     (decl [p: auto = (init [] : Point), values: [int 2] = []])
                     (set! p [3, 4])
                     (clo/infix \"+\" (total [p.x p.y]) (total (make-point 5)) (get values 0)))" :cpp)]
      (spit client (str "struct Point { int x, y; };\n" (compiler/emit :cpp forms {})
                        "int main() { return probe() != 14; }"))
      (run {} "clang++" "-x" "c++" "-std=c++17" "-pedantic-errors" "-Wall" "-Werror" (str client) "-o" exe)
      (run {} exe))
    (let [forms (read-forms
                  "##(include :<> \"cmath\")
                   (cpp/namespace math
                     (using std::abs std::cos)
                     (defn magnitude: double [x: double] (clo/infix \"+\" (abs x) (cos 0.0))))" :cpp)]
      (spit client (str (compiler/emit :cpp forms {})
                        "int main() { return math::magnitude(-0.5) != 1.5; }"))
      (run {} "clang++" "-x" "c++" "-std=c++17" "-pedantic-errors" "-Wall" "-Werror" (str client) "-o" exe)
      (run {} exe))
    ;; The header calls an earlier function. Its C++ object must be ready
    ;; before the later initializer runs, even with optimizations enabled.
    (let [forms (read-forms
                  "(defn backendReady: int [] 7)
                   ##(include \"worker.h\")
                   (decl [installed: int | static = (install)])
                   (defn await-ready: bool [required: int]
                     (decl [guard: Guard = (Guard mutex)])
                     (signalReady.wait_for guard (std::chrono::milliseconds 2)
                       (fn: bool [] (clo/infix \"==\" received required))))")
          code (compiler/emit :cpp forms {})]
      (spit (fs/file dir "worker.h")
            "#include <condition_variable>
#include <mutex>
struct Registry { int value; Registry() : value(backendReady()) {} };
static Registry registry;
static int install() { return registry.value; }
using Guard = std::unique_lock<std::mutex>;
static std::mutex mutex;
static std::condition_variable signalReady;
static int received;
")
      (spit client (str code "
int main() {
    if (installed != 7 || await_ready(1)) return 1;
    received = 1;
    return !await_ready(1);
}
"))
      (run {} "clang++" "-x" "c++" "-std=c++17" "-O2" "-Wall" "-Werror" (str client) "-o" exe)
      (run {} exe))
    ;; A C caller can reach a C++ export. Assigning through an ARC slot
    ;; keeps the object alive until the last strong owner clears it.
    (let [forms (read-forms
                  "(using ObjectSlot: (* (objc/strong id)))
                   (defn store: void [slot: ObjectSlot, value: id]
                     (set! *slot value))
                   (defn probe: int | extern \"C\" [] (checkSlot))")
          code (compiler/emit :mm forms {})
          caller (fs/file dir "caller.c")
          object (fs/file dir "caller.o")]
      (assert (str/includes? code "using ObjectSlot = id __strong *;"))
      (spit caller "int probe(void);\nint main(void) { return probe(); }\n")
      (spit client (str "#import <Foundation/Foundation.h>\nstatic int checkSlot();\n" code "
static int checkSlot() {
    __weak id observed;
    id owner = nil;
    @autoreleasepool {
        NSObject *obj = [NSObject new];
        observed = obj;
        store(&owner, obj);
    }
    if (!observed) return 1;
    store(&owner, nil);
    return observed != nil;
}
"))
      (run {} "clang" "-c" (str caller) "-o" (str object))
      (run {} "clang++" "-x" "objective-c++" "-std=c++17" "-fobjc-arc" "-framework" "Foundation"
           "-Wall" "-Werror" (str client) "-x" "none" (str object) "-o" exe)
      (run {} exe))
    ;; A worker borrows its encoder and sees only its own command state.
    (let [forms (read-forms
                  "(defstruct Pass [encoder: (objc/unsafe-unretained id), serial: unsigned])
                   (decl [state: Pass | static thread_local])
                   (decl [writer: (objc/unsafe-unretained id) | static thread_local])
                   (defn remember: void [encoder: id, count: unsigned]
                     (decl [bytes: [char CAPACITY]])
                     (set! writer encoder)
                     (set! state.encoder encoder)
                     (dotimes [i: unsigned, count]
                       (set! bytes i (cast i : char))
                       (set! state.serial (clo/infix \"+\" state.serial 1)))
                     (consume bytes))")
          code (compiler/emit :mm forms {})]
      (assert (str/includes? code "static thread_local __unsafe_unretained id writer;"))
      (assert (str/includes? code "__unsafe_unretained id encoder;"))
      (spit client (str "#import <Foundation/Foundation.h>
#include <thread>
#include <cassert>
enum { CAPACITY = 4 };
static void consume(char *p) { assert(p[1] == 1); }
" code "
int main() {
    __weak NSObject *observed;
    @autoreleasepool {
        NSObject *owner = [NSObject new];
        observed = owner;
        remember(owner, 2);
        std::thread worker([] {
            assert(!writer && !state.encoder && !state.serial);
            remember(nil, 3);
            assert(state.serial == 3);
        });
        worker.join();
        assert(state.serial == 2 && writer == owner && state.encoder == owner);
    }
    assert(!observed);
}
"))
      (run {} "clang++" "-x" "objective-c++" "-std=c++17" "-fobjc-arc" "-framework" "Foundation"
           "-Wall" "-Werror" (str client) "-o" exe)
      (run {} exe))
    ;; Combined and split class declarations share the same instance methods.
    (let [emit #(compiler/emit :m (read-forms % :m) {})
          methods "(setNumber: void [n: int] (set! self->number n))
                   (number: int [] number)"
          proxy (emit (str "(objc/deftype Counter: NSObject [number: int] " methods ")"))
          split (emit (str "(objc/interface Counter: NSObject [number: int])
                            (objc/implementation Counter " methods ")"))
          marker (emit "(decl marker: void | static [])
                        (defn marker: void | (__attribute__ used noinline) static []
                          (__asm__ :volatile \"\\n\"))")]
      (assert (= split proxy))
      (assert (str/includes? marker "__attribute__((used, noinline))"))
      (assert (str/includes? marker "__asm__ volatile(\"\\n\")"))
      (spit client (str "#import <Foundation/Foundation.h>\n" marker proxy "
int main(void) {
    Counter *counter = [Counter new];
    [counter setNumber:7];
    marker();
    return [counter number] != 7;
}"))
      (run {} "clang" "-x" "objective-c" "-fobjc-arc" "-framework" "Foundation"
           "-Wall" "-Werror" (str client) "-o" exe)
      (run {} exe))
    ;; A saved block must not extend the lifetime of the window or layer.
    (let [forms (read-forms
                  "(decl [observed: (objc/weak id) | static])
                   (defn watch: void [owner: NSObject*]
                     (objc/synchronized (lockFor owner)
                       (set! observed (cast owner : id)))
                     (decl [window: (objc/weak (* NSObject)) | static])
                     (set! window owner)
                     (decl [weak-owner: (objc/weak (* NSObject)) = window])
                     (save (fn: id []
                             (when (clo/infix \"!=\" window weak-owner) (return observed))
                             (cast weak-owner : id))))")
          code (compiler/emit :m forms {})]
      (spit client (str "#import <Foundation/Foundation.h>
static int locks;
static id lockFor(id obj) { ++locks; return obj; }
static id (^saved)(void);
static void save(id (^callback)(void)) { saved = callback; }
" code "
int main(void) {
    @autoreleasepool {
        NSObject *owner = [NSObject new];
        watch(owner);
        if (locks != 1 || saved() != owner || observed != owner) return 1;
    }
    return saved() != nil || observed != nil;
}
"))
      (doseq [[compiler lang] [["clang" "objective-c"] ["clang++" "objective-c++"]]]
        (run {} compiler "-x" lang "-fobjc-arc" "-framework" "Foundation"
             "-Wall" "-Werror" (str client) "-o" exe)
        (run {} exe)))
    (let [forms (read-forms
                  "(defn countMethod: SEL [] #[:count])
                   (defn setCountMethod: SEL [] #[:count _])
                   (defn bindMethod: SEL [] #[:bind _ :atIndex _])
                   (defn render: int [encoder: id]
                     #[encoder :bind #[encoder :source] :atIndex 2]
                     #[encoder :bind @\"name; #[]\" :atIndex 3]
                     #[encoder :count 1]
                     #[encoder :count])" :m)
          code (compiler/emit :m forms {})]
      (assert (str/includes? code "@selector(count)"))
      (assert (str/includes? code "@selector(count:)"))
      (assert (str/includes? code "@selector(bind:atIndex:)"))
      (assert (str/includes? code "[encoder count:1]"))
      (assert (str/includes? code "[encoder count]"))
      (assert (str/includes? code "[encoder bind:[encoder source] atIndex:2]"))
      (assert (str/includes? code "[encoder bind:@\"name; #[]\" atIndex:3]"))
      (spit client (str "@interface Encoder
- (id)source;
- (void)bind:(id)source atIndex:(int)index;
- (void)count:(int)n;
- (int)count;
@end\n" code))
      (doseq [lang ["objective-c" "objective-c++"]]
        (run {} "clang" "-x" lang "-fsyntax-only" "-Wall" "-Werror" (str client))))
    (let [forms (read-forms "(defn f: int [] (compare \"plain\" @\"object\"))" :m)]
      (assert (str/includes? (compiler/emit :m forms {}) "compare(\"plain\", @\"object\")")))
    (let [source "(ns demo.m {:outputs [:m]})
                  ##(define SILENT)
                  (defn show: void | static [obj: id]
                    (objc/autoreleasepool
                      (display (objc/bridge obj : (* void)))
                      #[Logger :write @\"pair\" & 3 4]))
                  (defn main: int [argc: int, argv: (** char)]
                    (show (lookup (get argv 0)))
                    0)"
          code (:code (first (compiler/compile-module (compiler/read-module source)
                                                     "demo.m.clo" {:standalone true})))]
      (doseq [part ["#define SILENT\n" "static void show" "@autoreleasepool {"
                    "((__bridge void *)obj)" "[Logger write:@\"pair\", 3, 4]"
                    "\nint main(int argc, char **argv)"]]
        (assert (str/includes? code part) code))
      (spit client (str "@interface Logger\n+ (void)write:(id)format, ...;\n@end\n"
                        "void display(void *); id lookup(const char *);\n" code))
      (doseq [lang ["objective-c" "objective-c++"]]
        (run {} "clang" "-x" lang "-fobjc-arc" "-fsyntax-only" "-Wall" "-Werror" (str client))))
    (let [source "(ns startup.c {:outputs [:c]})
                  (decl [ready: int | static])
                  (defn start: void | (__attribute__ constructor) static [] (set! ready 1))
                  (defn main: int [] (clo/infix \"-\" 1 ready))"
          module (compiler/read-module source)]
      (spit client (:code (first (compiler/compile-module module "startup.c.clo" {:standalone true}))))
      (doseq [lang ["c" "c++"]]
        (run {} "clang" "-x" lang "-Wall" "-Werror" (str client) "-o" exe)
        (run {} exe)))
    ;; A second translation unit must see the exported thread-local definition.
    (let [source "(ns sample.h {:outputs [:h]})
                  (decl [channel: int | _Thread_local])
                  (decl [ratio: (const float) | static = 1.25f])
                  (defstruct (typedef Pair) [a: int, b: int])
                  (_Static_assert (clo/infix \"==\" (offsetof Pair b) (sizeof int)) \"pair layout\")
                  (defn sample: float [] ratio)"
          module (compiler/read-module source)
          code (:code (first (compiler/compile-module module "sample.h.clo" {:standalone true})))
          writer (fs/file dir "writer.c")]
      (assert (str/includes? code "static const float ratio"))
      (spit writer (str "#include <stddef.h>\n" code "\nvoid update(void) { channel = (int)(sample()*4); }\n"))
      (spit client "extern _Thread_local int channel;
                    void update(void);
                    int main(void) { update(); return channel != 5; }")
      (run {} "clang" "-std=c11" "-Wall" "-Werror" (str writer) (str client) "-o" exe)
      (run {} exe))
    (let [source "##(include \"cstring\")
                  (decl [label: (* (const char)) | static constexpr = \"VHF\"])
                  (decl [bytes: int | static constexpr = (clo/infix \"*\" 12 4)])
                  (static_assert (clo/infix \"==\" (sizeof float) 4))
                  (static_assert (clo/infix \"==\" bytes 48))
                  (defn main: int [] (strcmp label \"VHF\"))"
          code (compiler/emit :c (read-forms source) {})]
      (spit client code)
      (run {} "clang++" "-x" "c++" "-std=c++17" "-Wall" "-Werror" (str client) "-o" exe)
      (run {} exe)
      (spit client (str/replace code "== 48" "== 49"))
      (let [{:keys [exit err]} (p/shell {:continue true :err :string :shutdown p/destroy}
                                        "clang++" "-x" "c++" "-std=c++17" "-fsyntax-only" (str client))]
        (assert (and (pos? exit) (str/includes? err "static assertion failed")) err)))
    ;; math.h owns the signatures of direct native calls.
    (doseq [bad ["(fabsf 1f 2f)" "(fminf 1f)" "(atan2 1f)" "(call handlers 0 1 2)"]]
      (let [forms (read-forms (str "(defn f: float [] " bad ")"))
            code (compiler/emit :c forms {})]
        (spit client (str "#include <math.h>\n#include \"native.h\"\n" code))
        (let [{:keys [exit err]} (p/shell {:continue true :err :string :shutdown p/destroy}
                                         "clang" "-fsyntax-only" (str client))]
          (assert (and (pos? exit) (str/includes? err "arguments")) err))))
    ;; The host also resolves math names and overloads in shared modules.
    (doseq [target [:c :glsl]
            [expr output] [["(sinh (sin x))" "sinh(sin(x))"]
                           ["(atan2 x)" "atan2(x)"]
                           ["(atan x x)" "atan(x, x)"]
                           ["(min x (max x x))" "min(x, max(x, x))"]]]
      (let [forms (read-forms (str "(defn f: float [x: float] " expr ")"))
            code (compiler/emit target forms {})]
        (assert (str/includes? code (str "return " output ";")) code)))
    (let [module (compiler/read-module
                   "(ns calls {:outputs [:h :glsl]}) (defn f: double [] (unknown))")]
      (doseq [{:keys [code]} (compiler/compile-module module "calls.clo" {:standalone true})]
        (assert (str/includes? code "return unknown();") code)))))

;;——————————————————————————————————————————————————————————————————————————————
;; Host integration
;;——————————————————————————————————————————————————————————————————————————————

(defn host-tests [dir]
  (let [emit #(-> (compiler/read-module (str "(ns host.h {:outputs [:h] " %1 "})\n" %2))
                  (compiler/compile-module "host.h.clo" {:standalone true}) first :code)
        code (emit ""
                   "(defn make-pair: Pair | static inline [x: int] (init [x, 2] : Pair))
                    (defn read-x: int [p: (* (const Pair))] p->x)
                    (defn read-y: int [p: (> Pair struct *)] p->y)
                    (defn store: void [p: Pair*]
                      (when (clo/prefix \"!\" p) (return))
                      (set! *p (make-pair 3))
                      (set! saved *p))
                    (defn test: int []
                      (decl [bytes: [Byte 4]])
                      (decl [log: [char 4]])
                      (memcpy bytes \"a\\n\\t\" 4)
                      (memcpy log bytes 4)
                      (when (clo/infix \"!=\" (get log 1) 10) (return 0))
                      (when (clo/infix \"!=\" (get log 2) 9) (return 0))
                      (decl [pair: Pair = (make-pair 1)])
                      (store &pair)
                      (clo/infix \"+\" (read-x &pair) (read-y &saved)))")
        source (fs/file dir "host.c")
        exe (str (fs/path dir "host"))]
    (let [code (emit "" "(decl [enabled: bool | static = true]) (defn disable: void [] (set! enabled false))")]
      (assert (str/includes? code "static bool enabled = true;"))
      (assert (str/includes? code "enabled = false;")))
    (let [forms (read-forms "(defn enabled: bool [x: bool] x)")]
      (assert (str/includes? (compiler/emit :c forms {}) "bool enabled(bool x)"))
      (assert (str/includes? (compiler/emit :c forms {}) "bool enabled(bool x)"))
      (assert (str/includes? (compiler/emit :glsl forms {}) "bool enabled(bool x)")))
    ;; A numeric literal selects the int overload even when Clo tracks it as bool.
    (let [calls (emit "" "(defn check-literals: int []
                            (clo/infix \"+\" (pick true) (pick false) (pick 1) (pick 0)))")]
      (spit source (str "int pick(bool x) { return x ? 1 : 2; }
                         int pick(int x) { return x ? 4 : 8; }\n" calls
                        "int main() { return check_literals() != 15; }"))
      (doseq [lang ["c++" "objective-c++"]]
        (run {} "clang" "-x" lang "-std=c++17" "-Wall" "-Werror" source "-o" exe)
        (run {} exe)))
    ;; Match a separately compiled host's Boolean layout and callback ABI.
    (doseq [[lang std] [["c" "gnu89"] ["c" "c99"] ["c++" "c++17"]
                        ["objective-c" "c11"] ["objective-c++" "c++17"]]]
      (let [host (fs/file dir "flag-host.c")
            decls (emit "" "(defstruct Packet [active: bool, next: char, bits: [bool 2]])
                            (typedef Callback: (* (fn: bool [bool])))
                            (decl flip: bool | extern [x: bool])
                            (defn update: void [p: bool*, cb: Callback]
                              (set! *p (cb *p)))")]
        (spit host "#include <stdbool.h>\nbool flip(bool x) { return !x; }")
        (spit source (str "#include <stdbool.h>\n#include <stddef.h>\n" decls
                          "struct Native { bool active; char next; bool bits[2]; };
                           int main(void) {
                             struct Packet p = {false, 31, {false, true}};
                             bool (*cb)(bool) = flip;
                             update(&p.active, cb);
                             return !p.active || p.next != 31 || !p.bits[1]
                                 || sizeof(p) != sizeof(struct Native)
                                 || offsetof(struct Packet, next) != offsetof(struct Native, next);
                           }"))
        (run {} "clang" "-x" lang (str "-std=" std) "-Wall" "-Werror" source host "-o" exe)
        (run {} exe)))
    (let [math (emit "" "(defn magnitude: int [x: int] (abs x))
                         (defn positive: float [x: float] (abs x))
                         (defn wave: float [x: float] (sin x))
                         (defn bounded: int [] (max 0 (min (sample) 3)))")
          cpp (fs/file dir "math.cpp")]
      (spit cpp (str "#include <algorithm>\n#include <cmath>\n#include <cstdlib>\n"
                     "using namespace std;
                      int calls;
                      int sample() { ++calls; return 4; }\n" math
                     "int main() {
                        float x = -0.25f;
                        return magnitude(-2) != abs(-2) || positive(x) != abs(x)
                            || wave(x) != sin(x) || bounded() != 3 || calls != 1;
                      }"))
      (assert (str/includes? math "return abs(x);"))
      (run {} "c++" "-std=c++17" cpp "-o" exe)
      (run {} exe))
    (let [flags (emit "" "(defn matches: int [x: Flags, p: int*]
                            (when p (set! *p (& x 1)))
                            (while p (break))
                            (if (clo/infix \"&&\" p (& x MASK)) (return 1) (return 0))
                            0)
                          (defn present: int [p: int*] (if p 1 0))
                          (defn count-if: int [p: int*]
                            (decl [i = 0])
                            (while (clo/infix \"&&\" p (clo/prefix \"!\" i)) (set! i 1))
                            i)")]
      (spit source (str "typedef int Flags;\n#define MASK 1\n" flags
                        "int main(void) {
                           int x, i;
                           for (i = 0; i < 4; ++i)
                             if (matches(i, &x) != (i & MASK) || x != (i & 1)) return 1;
                           return matches(1, 0) || present(0) || !present(&x)
                               || count_if(0) || !count_if(&x);
                         }"))
      (run {} "cc" "-std=c99" source "-o" exe)
      (run {} exe))
    (let [storage (emit "" "(defn read-out: int []
                              (decl [x: int])
                              (decl [p: int*])
                              (decl [view: (> int const *)])
                              (fill &x)
                              (set! p &x)
                              (set! view p)
                              *view)")]
      (spit source (str "static void fill(int *p) { *p = 7; }\n" storage
                        "int main(void) { int x; fill(&x); return read_out() != x; }"))
      (run {} "cc" "-std=c99" source "-o" exe)
      (run {} exe))
    (let [refs (emit "" "(defn sum: int [x: int&, y: (const int)] (clo/infix \"+\" x y))
                         (defn read-count: Count [x: (> Count const &)] x)
                         (defn check-sum: int [x: int&] (sum x 2))")
          cpp (fs/file dir "refs.cpp")]
      (spit cpp (str "using Count = int;\n" refs
                     "int reference(int &x, const int y) { return x + y; }\n"
                     "int main() { int x = 7; return check_sum(x) != reference(x, 2) || read_count(x) != x; }"))
      (run {} "c++" "-std=c++17" cpp "-o" exe)
      (run {} exe))
    (assert (str/includes? code "\nvoid store(Pair *p)"))
    (assert (str/includes? code "static inline Pair make_pair"))
    (assert (str/includes? code "read_x(const Pair *p)"))
    (assert (str/includes? code "read_y(struct Pair *p)"))
    ;; A tag and a typedef may share a spelling and denote different C types.
    (let [pointers (emit "" "(defn inspect: void [a: History**, b: (> History struct **),
                                                 c: (> History struct const *)]
                               (return))")]
      (assert (str/includes? pointers "inspect(History **a, struct History **b, const struct History *c)"))
      (spit source (str "typedef int History; struct History { int x; };\n" pointers
                        "int main(void) { History *a = 0; struct History *b = 0; inspect(&a, &b, b); }"))
      (run {} "clang" "-std=c99" "-Wall" "-Werror" "-fsyntax-only" (str source)))
    (doseq [bad [":exports [missing]" ":exports [f f]" ":exports f"]]
      (assert (try (emit bad "(defn f: int [] 1)") false
                   (catch clojure.lang.ExceptionInfo _ true)) bad))
    (doseq [bad ["(ns f.c {:outputs [:c]}) (defn f: int | (__declspec dllimport) [] 0)"
                 "(ns f.h {:outputs [:h]}) (decl [^:dllimport x: int])"
                 "(ns f.c {:outputs [:c]}) (defn ^:extern-c f: int [] 0)"
                 "(ns f.h {:outputs [:h]}) (defn f: int [^:extern-c x: int] x)"
                 "(ns f.h {:outputs [:h]}) (defn f: void | (__attribute__ constructor) [] (start))"
                 "(ns f.c {:outputs [:c]}) (defn f: int | (__attribute__ constructor) [] 0)"
                 "(ns f.c {:outputs [:c]}) (defn f: void | (__attribute__ constructor) [x: int] (run x))"
                 "(ns f.c {:outputs [:c]}) (decl [^:constructor x: int | static])"
                 "(ns f.h {:outputs [:h]}) (defn f: int [^:export x: int] x)"
                 "(ns f.h {:outputs [:h]}) (defn ^:private f: int [] 1)"
                 "(ns f.h {:outputs [:h]}) (decl | extern ^:export f: int [])"
                 "(ns f.c {:outputs [:c]}) (defn ^:export f: int [] 1)"
                 "(ns f {:outputs [:h :glsl]}) (defn ^:export f: double [] 1.0)"]]
      (assert (try (compiler/compile-module (compiler/read-module bad) "f.clo" {}) false
                   (catch clojure.lang.ExceptionInfo _ true)) bad))
    ;; A pointer to const data can be rebound without allowing stores through it.
    (spit source (str (emit "" "(decl [saved: (* (const float)) | static])
                                (decl [item: (> Thing struct const *) | static])
                                (defn remember: void [p: (> Thing struct const *)] (set! item p))
                                (defn bind: void [p: (* (const float))] (set! saved p))")
                      "int main(void) { float a = 1, b = 2; remember(0); bind(&a); bind(&b); return item || *saved != 2; }"))
    (run {} "clang" "-std=c99" "-Wall" "-Werror" (str source) "-o" exe)
    (run {} exe)
    ;; Shared storage can have a single owner even when the owner exports no functions.
    (let [forms "(decl [shared-count: int]) (defn count-up: void [] (set! shared-count (clo/infix \"+\" shared-count 1)))"
          owner (fs/file dir "owner.c")]
      (spit owner (str (emit "" forms) "void step(void) { count_up(); }"))
      (spit source (str (emit "" "(decl [shared-count: int | extern]) (decl step: void | extern [])")
                        "int main(void) { step(); return shared_count != 1; }"))
      (run {} "clang" "-std=c99" "-fno-common" (str owner) (str source) "-o" exe)
      (run {} exe))
    (let [flags "(defn choose: unsigned [n: unsigned]
                   (decl [result: unsigned = n])
                   ##(if (clo/infix \"&&\" ENABLE (clo/prefix \"!\" SKIP))
                       (set! result (clo/infix \"+\" n 1))
                       (set! result (clo/infix \"-\" n (cast 1 : unsigned))))
                   ##(when (clo/infix \"||\" EXTRA MORE) (set! result (clo/infix \"*\" 2 n)))
                   (decl [copy: Count])
                   (set! copy (cast result : Count))
                   (cast copy : unsigned))
                 (defn negate: Pair [v: Pair] (clo/prefix \"-\" v))
                 (defn phase: unsigned [n: unsigned]
                   (clo/infix \"+\" (clo/infix \"/\" n (cast 60 : unsigned)) (clo/infix \"%\" n 60)))"]
      (spit source (str "typedef unsigned Count; typedef float Pair __attribute__((ext_vector_type(2)));\n" (emit "" flags)
                        "int main(void) { return negate((Pair){1,2})[1] != -2 || choose(5) != EXPECT || phase(90) != 31; }"))
      (doseq [[expect defs] [[4 []] [4 ["-DENABLE=0"]] [6 ["-DENABLE"]] [4 ["-DENABLE" "-DSKIP"]] [10 ["-DMORE"]]]]
        (apply run {} "clang" "-std=c99" "-Wall" "-Werror" (str source) "-o" exe (str "-DEXPECT=" expect) defs)
        (run {} exe)))
    ;; Alternatives can share an exported name. Both bodies must check.
    (let [choice "##(if (defined MODE)
                       (defn select-mode: int [] 1)
                       (defn select-mode: int [] 0))"]
      (spit source (str (emit "" choice) "\nint main(void) { return select_mode() != EXPECT; }"))
      (doseq [[expect defs] [[0 []] [1 ["-DMODE=0"]] [1 ["-DMODE=1"]]]]
        (apply run {} "clang" "-std=c99" "-Wall" "-Werror" (str source) "-o" exe (str "-DEXPECT=" expect) defs)
        (run {} exe))
      (assert (try (compiler/emit :glsl (read-forms choice) {}) false
                   (catch clojure.lang.ExceptionInfo _ true))))
    (let [pointer "(defn identity-ptr: (* (const char)) [p: (* (const char))] p)"]
      (spit source (str (emit "" (str "(decl label: (* (const char)) | extern []) " pointer))
                        "const char *label(void) { return \"ok\"; }\n"
                        "int main(void) { return identity_ptr(label())[0] != 'o'; }"))
      (run {} "clang" "-std=c99" "-Wall" "-Werror" (str source) "-o" exe)
      (run {} exe))
    (let [table (fn [spec]
                  (emit "" (str "(defn cell: int []
                                   (decl [grid: " spec " | static = [[1 2] [3 4] [5 6]]])
                                   (get-in grid [2 1]))")))
          flat (table "[(const int) 3 2]")]
      (assert (= flat (table "[[(const int) 2] 3]")))
      (assert (str/includes? flat "static const int grid[3][2]"))
      (let [global (emit "" "(decl [grid: [(const int) 3 2] | static = [[1 2] [3 4] [5 6]]])
                             (defn cell: int [] (get-in grid [2 1]))")]
        (assert (str/includes? global "static const int grid[3][2] = {{1, 2}, {3, 4}, {5, 6}};"))
        (spit source (str global "int main(void) { return cell() != 6; }"))
        (run {} "clang" "-std=c99" "-Wall" "-Werror" (str source) "-o" exe)
        (run {} exe))
      (assert (= (emit "" "(defn f: void [x: [float 2 3 4]] (return))")
                 (emit "" "(defn f: void [x: [[float 3 4] 2]] (return))")))
      (assert (str/includes? (emit "" "(defn f: void [x: (array int 2)] (return))")
                             "array<int, 2> x")))
    (let [aliases "(typedef EndFrame: (* (fn: void [])))
                   (typedef FrameRow: [float 3])"
          code (emit "" aliases)]
      (assert (str/includes? code "typedef void (*EndFrame)(void);"))
      (assert (str/includes? code "typedef float FrameRow[3];"))
      (spit source (str code "
static FrameRow row;
static void finish(void) { row[2] = 1; }
int main(void) {
    EndFrame end = finish;
    EndFrame *slot = &end;
    (*slot)();
    return row[2] != 1;
}"))
      (doseq [[lang std] [["c" "c99"] ["c++" "c++17"]]]
        (run {} "clang" "-x" lang (str "-std=" std) "-Wall" "-Werror" (str source) "-o" exe)
        (run {} exe)))
    (let [callbacks (emit "" "(defstruct Hooks
                                [start: (* (fn: void [])),
                                 pick: (* (fn: (* int) [int int]))])
                              (defn dispatch: int [hooks: (> Hooks struct *), apply: (* (fn: int [int]))]
                                (decl [start: (* (fn: void [])) | static])
                                (decl [transform: (* (fn: int [int])) = apply])
                                (set! start hooks->start)
                                (start)
                                (transform #*(hooks->pick 2 3)))")]
      (assert (str/includes? callbacks "void (*start)(void)"))
      (spit source (str callbacks "
static int x;
static void begin(void) { x = 1; }
static int *pick(int a, int b) { x += a * b; return &x; }
static int twice(int i) { return 2 * i; }
int main(void) {
    struct Hooks hooks = {begin, pick};
    return dispatch(&hooks, twice) != 14;
}"))
      (doseq [[lang std] [["c" "c99"] ["c++" "c++17"]]]
        (run {} "clang" "-x" lang (str "-std=" std) "-Wall" "-Werror" (str source) "-o" exe)
        (run {} exe)))
    (let [pointers (emit "" "(defn bump: int [x: int**]
                                (set! **x (clo/infix \"+\" **x 1))
                                **x)")]
      (spit source (str pointers "
int main(void) {
    int value = 1, *p = &value;
    return bump(&p) != 2 || value != 2;
}"))
      (doseq [[lang std] [["c" "c99"] ["c++" "c++17"]]]
        (run {} "clang" "-x" lang (str "-std=" std) "-Wall" "-Werror" (str source) "-o" exe)
        (run {} exe)))
    (let [nested (emit "" "(defn rows: (* (* (const char))) [p: (* (* (* (const char))))]
                              *p)
                            (defn initial: int [names: [(* (* (const char))) 2]]
                              (get-in names [1 0 0]))")]
      (assert (= nested (emit "" "(defn rows: (** (const char)) [p: (*** (const char))]
                                    *p)
                                  (defn initial: int [names: [(** (const char)) 2]]
                                    (get-in names [1 0 0]))")))
      (assert (str/includes? nested "const char **rows(const char ***p)"))
      (assert (str/includes? nested "const char **names[2]"))
      (spit source (str nested "
int main(void) {
    const char *name = \"Ada\";
    const char **table = &name;
    const char **names[2] = {0, rows(&table)};
    return initial(names) != 'A';
}"))
      (doseq [[lang std] [["c" "c99"] ["c++" "c++17"]]]
        (run {} "clang" "-x" lang (str "-std=" std) "-Wall" "-Werror" (str source) "-o" exe)
        (run {} exe)))
    (assert (str/includes? code "read_x(const Pair *p)"))
    (assert (str/includes? code "read_y(struct Pair *p)"))
    (spit source (str "#include <string.h>\ntypedef unsigned char Byte;\ntypedef struct Pair { int x, y; } Pair; static Pair saved;\n" code
                      "int main(void) { store(0); return test() != 5; }"))
    (run {} "clang" "-std=c99" "-Wall" "-Werror" (str source) "-o" exe)
    (run {} exe)
    (spit source (str (emit "" "(defn row: (* [int 3]) [p: void*] (cast p : (* [int 3])))
                                (defn handler: (* (fn: int [int])) [f: (* (fn: int [int]))] f)")
                      "int inc(int n) { return n + 1; }
int main(void) {
  int a[3] = {1, 2, 3};
  return row(&a) != &a || handler(inc)(1) != 2;
}"))
    (run {} "clang" "-std=c99" "-Wall" "-Werror" (str source) "-o" exe)
    (run {} exe)
    (doseq [bad ["##(if MODE (defn f: int [] 0) (defn f: int [] (return)))"
                 "##(if (defined A B) (decl f: int | extern []) (decl g: int | extern []))"
                 "##(if MODE (do) (decl f: int | extern []))"
                 "##(if MODE (decl f: int | extern []))"
                 "(defn f: void [] (cast 1 : float))"
                 "(defn f: void [] (cast void))"
                 "(defn f: void [] (return 1))"
                 "(defn f: void [] (set! (deref) 1))"
                 "(defn f: int [] (decl [last-ms = 0]) (set! last_ms 1) last-ms)"
                 "(defn f: int [] ##(if MODE 1 2))"
                 "(defn f: void [] ##(when (fetch) (return)))"
                 "(defn f: void [] ##(when MODE))"
                 "(defn f: void [] ##(if MODE (return)))"
                 "(defn f: void [] ##(if MODE (return) (return 1)))"
                 "(defn f: void [] (run (objc/block : void [])))"
                 "(defn f: void [] (run (objc/block : int [x: int, x: int] x)))"
                 "(defn f: void [] (while true (run (fn: void [] (break)))))"
                 "(defn f: void [] (while true (run (objc/block : void [] (break)))))"
                 "(decl [x: (objc/unsafe-unretained int) | static thread_local]) (defn f: void [] (run))"
                 "(defn f: void [] (decl [x: (objc/weak int) = 1]))"
                 "(defn f: void [] (decl [x: (objc/weak id id) = obj]))"
                 "(typedef Bad)"
                 "(typedef Bad: (* (fn void [])))"
                 "(typedef Bad: (* (fn: void [void])))"
                 "(typedef Bad: int float)"
                 "(defn f: int [a: [[int] 3]] 0)"
                 "(defn f: int [a: [[int 0] 3]] 0)"
                 "(defn f: void [x: void&] (return))"
                 "(defn f: void [x: (const void)] (return))"
                 "(defn f: void [] (decl [a: [[int 2] 1] = [[1]]]))"
                 "(defn f: int [cb: (* (fn: int [void]))] 0)"
                 "(defn f: int [cb: (* (fn: int int))] 0)"
                 "(defn f: int [cb: (* (fn: int [] extra))] 0)"
                 "(defn f: int [cb: (fn: int [])] 0)"
                 "(defn f: [int 3] [] 0)"
                 "(typedef Bad: (* (fn: [int 3] [])))"
                 "(defn f: Pair [] (init Pair x y))"
                 "(defn f: Pair [] (init : Pair))"]]
      (assert (try (emit "" bad) false (catch clojure.lang.ExceptionInfo _ true)) bad))))

;;——————————————————————————————————————————————————————————————————————————————
;; Reader and literals
;;——————————————————————————————————————————————————————————————————————————————

(defn comment-tests []
  (let [swift (compiler/load-language "swift")]
    (doseq [[kind dialect] (assoc compiler/dialects :swift swift)]
      (let [form (case kind
                   (:java :cs) "(defclass Foo (Run: void []\n ;; inside\n (work)))"
                   :kt "(defn f: Int []\n ;; inside\n (return 1))"
                   :swift "(defn f: Int []\n ;; inside\n 1)"
                   (:plist :mobileconfig) (plist-source "[1\n ;; inside\n 2]")
                   :html "[body\n ;; inside\n [br]]"
                   :css "[body\n ;; inside\n {:margin 0}]"
                   (:js :lua :py) "(defn f []\n ;; inside\n 1)"
                   "(defn f: int []\n ;; inside\n 1)")
            code (compiler/compile-source dialect (str ";; head\r\n" form " ; tail\n;; end"))]
        (assert (= (compiler/compile-source dialect (str/replace form " ;; inside\n" "")) code) code))))
  (let [module (compiler/read-module
                 ";; file
                  (ns sample {:outputs [:js :py]})
                  #?(:js (decl [a | let = 1]) :py (decl [a = 1]))
                  ;; shared
                  #?(:js ;; script
                     (decl [b | let = 2]) :py ;; python
                     (decl [b = 3]))
                  #?@(:js [;; selected
                           (log \"; string\")]
                      :py [;; other
                           (print a)])")
        outputs (mapv :code (compiler/compile-module module "sample.clo" {}))]
    (assert (= ["let a = 1;\nlet b = 2;\nlog(\"; string\");\n"
                "a = 1\nb = 3\nprint(a)\n"] outputs) outputs))
  (let [js #(compiler/compile-source (compiler/dialect :js) %)]
    (assert (= (js "(defn f [] (decl [{x ...rest} | const = obj]) {:x x :y [nil true]})")
               (js "(defn f [] (decl [{x ;; field\n ...rest} | const = obj]) {:x x ;; value\n :y [nil ;; item\n true]})"))))
  (let [dialect (compiler/dialect :glsl)
        code (compiler/compile-source dialect ";; shader\n\n##(version 300 es)\n(decl [uv: vec2])")]
    (assert (str/starts-with? ((:standalone dialect) code {}) "#version 300 es\n// Generated by Clo\n"))))

(defn operator-declaration-tests [dir]
  (let [kinds [:c :cpp :m :mm :h :glsl :metal :swift :java :kt :cs :js :py :lua]
        emit #(example-output (compiler/dialect %1) {:context "expression" :text %2})]
    (doseq [kind kinds
            :let [language (compiler/dialect kind)]]
      (assert (seq (:operators language)) kind)
      (doseq [[head options] (:operators language)]
        (doseq [context (if (= :only (:statement options)) [:statements]
                           (if (:statement options) [:expressions :statements] [:expressions]))]
          (assert (= options (:clo/operator (meta (get-in language [context (symbol head)])))) [kind head context])))
      (assert (= "(a + b)" (emit kind "(+ a b)")) kind)
      (assert (= "(-(-2))" (emit kind "(- -2)")) kind)
      (assert (fails? #(emit kind "(+)")))
      (assert (fails? #(emit kind "(== a)"))))
    (assert (= "(a < b < c)" (emit :py "(< a b c)")))
    (assert (= "((-2) ** 2)" (emit :js "(** -2 2)")))
    (assert (= "((-2) ^ 2)" (emit :lua "(^ -2 2)")))
    (assert (= "(a and b)" (emit :kt "(and a b)")))
    (assert (= "(a && b && c)" (emit :kt "(&& a b c)")))
    (assert (= "(x is not None)" (emit :py "(is-not x None)")))
    (doseq [kind (remove #{:py} kinds)]
      (assert (fails? #(emit kind "(< a b c)")) kind))
    (doseq [kind [:css :html :plist :mobileconfig]]
      (assert (not (:operators (compiler/dialect kind))) kind))
    (doseq [[kind source] [[:c "(** a b)"] [:kt "(^ a b)"] [:lua "(& a b)"]]]
      (assert (fails? #(emit kind source)) [kind source])))
  (let [error (try (compiler/compile-source (compiler/dialect :js) "\n\n(log (== x))")
                   nil (catch clojure.lang.ExceptionInfo e e))]
    (assert error)
    (assert (= {:row 3 :col 6} (select-keys (meta (:form (ex-data error))) [:row :col]))))
  ;; Loading by path uses its sibling Markdown; changing only the data changes calls.
  (let [source (fs/file dir "operators.clj")
        guide (fs/file dir "operators.md")
        body "(defn sum: int [a b: int] (plus a b))"
        declaration #(spit guide (str "# Test\n\n```edn operators\n" % "\n```\n"))]
    (spit source "(assoc clo.c/dialect :id :operator-test)")
    (declaration "{\"plus\" {:token \"+\" :infix 2}}")
    (let [language (compiler/load-dialect-file source)]
      (assert (str/includes? (compiler/compile-source language body) "return (a + b);"))
      (assert (fails? #(compiler/compile-source language "(defn f: int [] (+ 1 2))")))
      (assert (fails? #(compiler/compile-source language "(defn f: int [] (plus 1 2 3))"))))
    (let [input (fs/file dir "operator-source.clo")]
      (spit input body)
      (assert (= (with-out-str (compiler/fragment! source input))
                 (with-out-str (compiler/fragment! guide input)))))
    (declaration "{\"plus\" {:token \"+\" :infix :chain :associativity :left}}")
    (assert (str/includes?
              (compiler/compile-source (compiler/load-dialect-file source) "(defn f: int [] (plus 1 2 3))")
              "return (1 + 2 + 3);"))
    (declaration "{}")
    (assert (not (get-in (compiler/load-dialect-file source) [:expressions 'plus])))
    ;; Installing a fresh declaration also removes inherited registered operators.
    (assert (not (get-in (operators/install (compiler/dialect :c) {}) [:expressions '+])))
    (doseq [table ["[]" "{\"+\" {:infix 1}}" "{\"+\" {:infix :many}}"
                   "{\"-\" {:prefix 2}}" "{\"+\" {:infix :chain}}"
                   "{\"plus\" {:prefix true :token \"is not\"}}"
                   "{\"+\" {:infix 2} \"plus\" {:token \"+\" :infix 2}}" "{\"+\" {:infix 2 :unknown true}}"
                   "{\"+\" {:infix 2 :associativity :right}}"
                   "{\"+\" {:infix :chain :associativity :right :grouping :left}}"
                   "{\"+\" {:infix 2 :condition false}}" "{\"+\" {:prefix true :logical :and}}"
                   "{\"bad op\" {:infix 2}}" "{\"+\" {:infix 2 :token \"+; run()\"}}"
                   "{\"+\" {:infix 2}, \"+\" {:infix 2}}" "{} {}" "#=(exit)"]]
      (declaration table)
      (assert (fails? #(compiler/load-dialect-file source)) table))
    (declaration "{\"if\" {:infix 2}}")
    (assert (fails? #(compiler/load-dialect-file source))))
  (let [file (fs/file dir "duplicate-operators.md")]
    (spit file "```edn operators\n{}\n```\n```edn operators\n{}\n```\n")
    (assert (fails? #(operators/read-table file)))))

(defn mutation-operator-tests [dir]
  (let [emit #(example-output (compiler/dialect %1) {:context %2 :text %3})
        mutation-kinds [:c :cpp :h :m :mm :metal :glsl :java :cs :kt :js]
        programming-kinds (concat mutation-kinds [:swift :py :lua])]
    (doseq [kind programming-kinds]
      (assert (not (get-in (compiler/dialect kind) [:operators "="])) kind))
    (doseq [kind mutation-kinds]
      (assert (= "(++n)" (emit kind "expression" "(++ n)")) kind)
      (assert (= "(n++)" (emit kind "expression" "(__++ n)")) kind)
      (assert (= (str "--n" (:end (compiler/dialect kind))) (emit kind "statement" "(-- n)")) kind)
      (assert (= (str "n--" (:end (compiler/dialect kind))) (emit kind "statement" "(__-- n)")) kind)
      (doseq [source ["(++)" "(++ a b)" "(__++)" "(__++ a b)"]]
        (assert (fails? #(emit kind "expression" source)) [kind source])))
    (doseq [kind (remove #{:lua} programming-kinds)
            [head options] (:operators (compiler/dialect kind))
            :when (and (:statement options) (:infix options))]
      (let [source (str "(" head " target value)")]
        (assert (= (str "target " head " value" (:end (compiler/dialect kind)))
                   (emit kind "statement" source)) [kind source])
        (if (= :only (:statement options))
          (assert (fails? #(emit kind "expression" source)) [kind source])
          (assert (= (str "(target " head " value)") (emit kind "expression" source)) [kind source]))
        (doseq [args ["" "target" "target value extra"]]
          (assert (fails? #(emit kind "statement" (str "(" head " " args ")"))) [kind head args]))))
    (doseq [[kind source] [[:swift "(++ n)"] [:py "(__++ n)"] [:lua "(+= n 1)"]
                           [:java "(__! value)"] [:cs "(__!! value)"] [:glsl "(-> p field)"]]]
      (assert (fails? #(emit kind "expression" source)) [kind source]))
    (doseq [kind [:c :cpp :m :mm :h]]
      (assert (= "(pointer -> field)" (emit kind "expression" "(-> pointer field)")) kind))
    (doseq [kind [:c :swift :cs :kt :js :py :lua]]
      (assert (= "(x + 1)" (emit kind "expression" "(clo/-> x (+ 1))")) kind))
    (assert (= "((a = b)!)" (emit :cs "expression" "(clo/postfix \"!\" (set! a b))")))
    (assert (= "((await task)!)" (emit :cs "expression" "(__! (await task))")))
    (assert (= "((-2)!)" (emit :cs "expression" "(clo/postfix \"!\" -2)")))
    (doseq [source ["(clo/postfix op x)" "(clo/postfix \"\" x)" "(clo/postfix \"++; f()\" x)"
                    "(clo/postfix \"word\" x)" "(clo/postfix \"++\")" "(clo/postfix \"++\" a b)"]]
      (assert (fails? #(emit :js "expression" source)) source))
    (let [source "#?(:c (^= flags mask) :py (@= matrix rhs) :glsl (^^ a b)
                     :kt (__!! value) :swift (__! value))"]
      (doseq [[kind form] [[:c (list (symbol "^=") 'flags 'mask)]
                           [:py (list (symbol "@=") 'matrix 'rhs)]
                           [:glsl (list (symbol "^^") 'a 'b)]
                           [:kt '(__!! value)] [:swift '(__! value)]]]
        (assert (= [form] (read-forms source kind)) kind)))
    (assert (= '[value! reset!] (read-forms "value! reset!" :js)))
    (assert (= '[value! reset!] (read-forms "value! reset!" :swift)))
    (doseq [table [{"__++" {:token "++" :postfix 2}}
                   {"__++" {:token "++" :postfix true :prefix true}}
                   {"__++" {:token "++" :postfix true :infix 2}}
                   {"__++" {:token "words" :postfix true}}
                   {"+=" {:infix 2 :statement false}}
                   {"+=" {:infix 2 :statement :sometimes}}
                   {"__++" {:token "++" :postfix true} "post" {:token "++" :postfix true}}]]
      (assert (fails? #(operators/validate table)) table))
    (let [language (operators/install (compiler/dialect :c) {})]
      (doseq [context [:expressions :statements], head '[+= ++ __++]]
        (assert (not (get-in language [context head])) [context head]))
      (assert (get-in language [:statements 'set!])))
    (assert (fails? #(operators/install (compiler/dialect :c) {"set!" {:token "+=" :infix 2 :statement :only}})))
    (assert (fails? #(operators/install (dissoc (compiler/dialect :c) :operator-statement)
                                       {"+=" {:infix 2 :statement :only}}))))
  ;; Native punctuation also remains usable in explicit substitution patterns.
  (doseq [[kind head] [[:c "^="] [:py "@"] [:py "@="] [:glsl "^^"]]]
    (let [source (str "#clo {:langs [" kind "] :subs {(" head " a b) [(combine a b)]}}"
                      "(use (" head " left right))")]
      (assert (= '[(use (combine left right))]
                 (get-in (compiler/read-module source) [:forms kind])) [kind head])))
  ;; Native compilation checks old/new values and side effects on computed targets.
  (let [source "(decl next-index: int [])
                (decl amount: int [])
                (defn before: int [value: int*] (++ *value))
                (defn after: int [value: int*] (__++ *value))
                (defn change: void [values: int*]
                  (+= (get values (next-index)) (amount)))"
        driver "#include <assert.h>
                static int indices, amounts;
                int next_index(void) { ++indices; return 0; }
                int amount(void) { ++amounts; return 4; }
                int main(void) {
                  int n = 1, values[] = {3};
                  assert(before(&n) == 2 && n == 2);
                  assert(after(&n) == 2 && n == 3);
                  change(values);
                  assert(values[0] == 7 && indices == 1 && amounts == 1);
                  return 0;
                }"]
    (doseq [[kind language std] [[:c "c" "c11"] [:cpp "c++" "c++17"]]]
      (let [file (fs/file dir (str "mutations." (name kind)))
            exe (str file ".out")]
        (spit file (str (compiler/compile-source (compiler/dialect kind) source) driver))
        (run {} "clang" "-x" language (str "-std=" std) "-Wall" "-Werror" (str file) "-o" exe)
        (run {} exe))))
  ;; += must preserve Python's in-place protocol and aliases to the same list.
  (let [file (fs/file dir "mutations.py")]
    (spit file (str (compiler/compile-source (compiler/dialect :py)
                      "(defn change [items] (+= (get items (next-index)) (amount)))")
                   "\nindices = amounts = 0\n"
                   "def next_index():\n  global indices\n  indices += 1\n  return 0\n"
                   "def amount():\n  global amounts\n  amounts += 1\n  return [2]\n"
                   "original = [1]\nitems = [original]\nchange(items)\n"
                   "assert original == [1, 2] and items[0] is original\nassert indices == amounts == 1\n"))
    (run {} "python3" (str file)))
  ;; C++ overloads can give += and the two ++ positions independent behavior.
  (let [file (fs/file dir "overloaded-mutations.cpp")
        exe (str file ".out")]
    (spit file (str "#include <cassert>\n"
                   "struct Counter {\n  int value;\n"
                   "  Counter& operator+=(int n) { value += n * 10; return *this; }\n"
                   "  Counter& operator++() { value += 2; return *this; }\n"
                   "  Counter operator++(int) { Counter old = *this; value += 3; return old; }\n};\n"
                   (compiler/compile-source (compiler/dialect :cpp)
                     "(defn add: void [counter: Counter&] (+= counter 2))
                      (defn before: Counter [counter: Counter&] (++ counter))
                      (defn after: Counter [counter: Counter&] (__++ counter))")
                   "int main() { Counter c{1}; add(c); assert(c.value == 21);\n"
                   "  assert(before(c).value == 23 && c.value == 23);\n"
                   "  assert(after(c).value == 23 && c.value == 26); }\n"))
    (run {} "clang++" "-std=c++17" "-Wall" "-Werror" (str file) "-o" exe)
    (run {} exe))
  ;; Logical assignments must keep the target language's short-circuit behavior.
  (let [file (fs/file dir "logical-mutations.js")]
    (spit file (str "function verify(value) { if (!value) throw new Error('mutation'); }\n"
                   (compiler/compile-source (compiler/dialect :js)
                     "(decl [calls | let = 0, enabled | let = false, fallback | let = null])
                      (defn step [] (++ calls) 7)
                      (&&= enabled (step))
                      (verify (== calls 0))
                      (||= enabled (step))
                      (??= enabled (step))
                      (??= fallback (step))
                      (verify (&& (== calls 2) (== enabled 7) (== fallback 7)))")))
    (run {} "node" (str file))))

(defn mutation-substitution-tests []
  (let [removed '[java/inc java/dec cs/inc cs/pre-inc div! rem! bit-and! bit-or! bit-xor!]
        stems ["c" "cpp" "objc" "objcpp" "header" "metal" "glsl"
               "java" "csharp" "javascript" "python" "kotlin" "swift"]]
    (doseq [stem stems
            :let [language (compiler/load-language stem)
                  kind (:id language)
                  guide (slurp (compiler/language-file (str stem ".md")))
                  [_ table] (re-find #"(?s)Suggested mutation aliases.*?```clojure\n(.*?)\n```" guide)
                  rows (re-seq #"(?m)^[{ ](\([^()\n]+\)) +(\([^()\n]+\))\}?$" table)
                  subs (str "{" (str/join " " (for [[_ pattern replacement] rows]
                                                (str pattern " [" replacement "]"))) "}")
                  header (str "#clo {:langs [" kind "] :subs " subs "}\n")
                  body (fn [value]
                         (case kind
                           (:java :cs) (str "(defclass Sample (sample: void [] " value "))")
                           :swift (str "(defn sample: Void [] " value ")")
                           :kt (str "(defn sample: Unit [] " value ")")
                           (:js :py) (str "(defn sample [] " value ")")
                           (str "(defn sample: void [] " value ")")))]]
      (assert (seq rows) stem)
      (doseq [context [:expressions :statements], head removed]
        (assert (not (get-in language [context head])) [kind head context]))
      (doseq [[_ pattern replacement] rows
              :let [alias (second (re-find #"^\((\S+)" pattern))
                    apply-args #(-> %
                                    (str/replace #"\bx\b" "(get counts (nextIndex))")
                                    (str/replace #"\bn\b" "(amount)"))
                    compile #(mapv :code (compiler/compile-module (compiler/read-module %) "Sample.clo" {}))]]
        (assert (not (get-in language [:expressions (symbol alias)])) [kind alias])
        (assert (not (get-in language [:statements (symbol alias)])) [kind alias])
        (assert (= (compile (str "#clo {:langs [" kind "]}\n" (body (apply-args replacement))))
                   (compile (str header (body (apply-args pattern))))) [kind alias])))))

(defn operator-substitution-tests []
  (let [emit #(example-output (compiler/dialect %1) {:context "expression" :text %2})]
    (doseq [kind [:c :cpp :h :m :mm :swift :glsl :metal :java :kt :cs :js :py :lua]]
      (doseq [head '[= not=]]
        (assert (not (get-in (compiler/dialect kind) [:expressions head])) [kind head]))
      (assert (= "(-next())" (emit kind "(clo/prefix \"-\" (next))")) kind)
      (assert (= "(-(-2))" (emit kind "(clo/prefix \"-\" -2)")) kind))
    (assert (= "(not ready)" (emit :py "(clo/prefix \"not\" ready)")))
    (assert (= "(+(++n))" (emit :cs "(clo/prefix \"+\" (++ n))")))
    (assert (= "(-(a = b))" (emit :cs "(clo/prefix \"-\" (set! a b))")))
    (doseq [bad ["(clo/prefix op x)" "(clo/prefix \"\" x)" "(clo/prefix \"!; f()\" x)"
                 "(clo/prefix \"not in\" x)" "(clo/prefix \"!\")" "(clo/prefix \"!\" a b)"]]
      (assert (fails? #(emit :js bad)) bad)))
  ;; Exact arities win even when the variadic row appears first.
  (let [header "#clo {:langs [:js]
                       :subs {(f a b ...) [(many a b ...)]
                              (f a) [(one a)]
                              (f a b) [(two a b)]
                              (one a) [(other a)]}}"
        forms #(get-in (compiler/read-module (str header %)) [:forms :js])]
    (assert (= '[(use f (one x) (two x y) (many x y z))]
               (forms "(use f (f x) (f x y) (f x y z))")))
    (assert (= '[(two (next) y)] (forms "(clo/-> (next) (f y))")))
    (assert (fails? #(forms "(f)"))))
  (doseq [rows ["(f a) [(g a)] (f b) [(h b)]"
                "(f a ...) [(g a ...)] (f a b ...) [(h a b ...)]"
                "f [g] (f a) [(g a)]"]]
    (assert (fails? #(compiler/read-module (str "#clo {:langs [:js] :subs {" rows "}} (use 1)"))) rows))
  ;; Type constructors only receive symbol rows. Dimensions are expressions.
  (let [source "#clo {:langs [:cpp]
                       :subs {real [float] Pointer [*]
                              (wrap a) [(value a)]
                              (* a b ...) [(clo/infix \"*\" a b ...)]
                              (> a b ...) [(clo/infix \">\" a b ...)]
                              (+ a b) [(clo/infix \"+\" a b)]}}
                (decl [p: (> real const *), callback: (* (fn: real [(* real)])),
                       q: (Pointer real), boxed: (wrap real),
                       array: [real (+ n 1)], threaded: (> real [(+ n 1)])])
                (decl [generic: <Box (wrap real)>])
                (use (* a b) (> a b) (wrap x))
                (cpp/new (wrap real))"
        forms (get-in (compiler/read-module source) [:forms :cpp])
        bindings (first forms)]
    (assert (= (first (read-forms
                       "(decl [p: (> float const *),
                               callback: (* (fn: float [(* float)])),
                               q: (* float), boxed: (wrap float),
                               array: [float (clo/infix \"+\" n 1)],
                               threaded: (> float [(clo/infix \"+\" n 1)])])" :cpp))
               bindings))
    (assert (= '((wrap float)) (:args (nth (second (second forms)) 2))))
    (assert (= '(use (clo/infix "*" a b) (clo/infix ">" a b) (value x)) (nth forms 2)))
    (assert (= '(cpp/new (wrap float)) (nth forms 3))))
  ;; The target opts type-bearing arguments in; Python's is remains a value operator.
  (doseq [[kind test expected]
          [[:swift "(is x (fn: real [real]))" '(is x (fn :clo/type Int [Int]))]
           [:kt "(as x (fn [real] real))" '(as x (fn [Int] Int))]
           [:py "(is x (fn [real] real))" '(is x (value [Int] Int))]]]
    (let [source (str "#clo {:langs [" kind "] :subs {real [Int] (fn ...) [(value ...)]}} " test)]
      (assert (= [expected] (get-in (compiler/read-module source) [:forms kind])) kind)))
  (let [source "#clo {:langs [:swift] :subs {Key [String] Value [Int]}}
                (decl [lookup: {Key Value}])"]
    (assert (= '[(decl [lookup :clo/type {String Int}])]
               (get-in (compiler/read-module source) [:forms :swift]))))
  ;; A call row for equality never rewrites the declaration's bare = marker.
  (let [source "#clo {:langs [:js]
                       :subs {(= a b) [(clo/infix \"===\" a b)]
                              (- a) [(clo/prefix \"-\" a)]
                              (- a b ...) [(clo/infix \"-\" a b ...)]}}
                (decl [x | let = (- (next))])
                (use (= x 0) (- (left) (right) (last)))"
        module (compiler/read-module source)]
    (assert (= "let x = (-next());\nuse((x === 0), (left() - right() - last()));\n"
               (:code (first (compiler/compile-module module "operators.clo" {})))))))

(defn native-attribute-tests []
  (doseq [kind [:c :cpp :m :mm :h]]
    (let [emit #(compiler/compile-source (compiler/dialect kind) %)
          source "(defn f: int | (__attribute__ used) (__attribute__ noinline) static [] 1)"
          forms (read-forms (str source " (defn g: int [] 2)") kind)]
      (assert (= 2 (count forms)))
      (assert (str/includes? (emit source) "__attribute__((used)) __attribute__((noinline)) static int f("))
      (assert (= (emit "(defn g: int [] 2)") (compiler/emit kind forms {:only #{'g}})))
      (assert (= (emit source) (compiler/emit kind forms {:only #{'f}})))
      (assert (str/includes? (emit (str "#?@(" kind " [(decl f: int | (__declspec dllimport) [])]"
                                        " :java [(defclass T | @Deprecated)])"))
                             "__declspec(dllimport) int f("))
      (assert (str/includes? (emit "(decl [x: int | static (__attribute__ used) = 1])")
                             "static __attribute__((used)) int x = 1;"))
      (assert (str/includes? (emit "(typedef A: int | (__attribute__ (aligned 16)))")
                             "__attribute__((aligned(16))) typedef int A;"))
      (assert (str/includes? (emit "(defn f: void [] (decl [x: int | (__attribute__ unused) = 1]))")
                             "__attribute__((unused)) int x = 1;"))
      (doseq [bad ["@(__attribute__ used) (decl [x: int])" "(decl [x: int | (__attribute__)])"
                   "(decl f: int | (__declspec) [])"
                   "@(__declspec) (decl f: int [])" "@(other x) (decl [x: int])"
                   "@(__attribute__ used) (run)" "(defn f: void [] (__declspec dllimport))"
                   "(defn f: void [] (__attribute__ used))"]]
        (assert (fails? #(emit bad)) [kind bad]))))
  (doseq [kind [:metal :glsl]]
    (assert (fails? #(compiler/compile-source (compiler/dialect kind) "(defn f: void | (__attribute__ used) [] (return))")))
    (assert (fails? #(read-forms "@(__attribute__ used) [x: float = 0.0]" kind)))))

(defn reader-tests []
  (let [names (mapv symbol ["nil" "true" "false"])]
    (doseq [id (keys compiler/dialects)]
      (let [forms (read-forms "nil true false" id)]
        (assert (= names forms) id)
        (assert (= [1 5 10] (map (comp :col meta) forms)) id)
        (assert (= names (read-forms (str "#?@(" id " [nil true false])") id)) id)))
    (assert (= (list 'addr (first names)) (first (read-forms "&nil" :c))))
    (assert (= (list 'py/spread (second names)) (first (read-forms "*true" :py)))))
  (doseq [kind [:c :cpp :m :mm :h]]
    (let [emit #(compiler/compile-source (compiler/dialect kind) %)
          source "(defn f: int [] (__asm__ \"nop\n  nop\"))"
          code (emit source)]
      (assert (str/includes? code "__asm__(\"nop\\n  nop\");") kind)
      (assert (not (str/includes? code "return __asm__")) kind)
      (assert (= code (emit (str "#?(" kind " " (str/replace source "\n" "\\n") " :js (f))"))) kind)
      (assert (str/includes? (emit "(defn f: float [x: float] (__builtin_sqrtf x))")
                             "return __builtin_sqrtf(x);") kind)))
  (doseq [kind [:c :cpp :m :mm :h]]
    (let [emit #(compiler/compile-source (compiler/dialect kind) %)
          source "(defn f: void [n: int] (case n 1 ,2, 3 (return)))"]
      (assert (str/includes? (emit (str "#?(" kind " " source " :js (decl [xs | let = [1, , 2]]))"))
                             "case 1:\n    case 2:\n    case 3: {") kind)))
  (doseq [kind [:c :cpp :m :mm :h :metal :glsl :java :cs :py]]
    (assert (= '[x :clo/type T] (read-forms "x: T" kind) (read-forms "x : T" kind)) kind)
    (assert (= '[a b c :clo/type T] (read-forms "a b c: T" kind)) kind)
    (assert (= [1 2 4] (let [[x _ t] (read-forms "x: T" kind)]
                         [(:col (meta x)) (:end-col (meta x)) (:col (meta t))])) kind)
    (doseq [old [":-" ":=" ":->"]]
      (assert (fails? #(read-forms old kind)) [kind old])))
  (doseq [kind [:js :lua]]
    (doseq [text ["(f: x)" "(f : x)"]]
      (assert (fails? #(read-forms text kind)) kind)))
  (assert (= '[x :clo/type T] (read-forms "#?@(:c [x: T] :py [(get a #[x:])])" :c)))
  (assert (= "a[x:]\n" (compiler/compile-source (compiler/dialect :py)
                                    "#?(:c (decl [x: int]) :py (get a #[x:]))")))
  (let [source "#?(:c (decl [x: int]) :py (get xs #[:, (clo/infix \"+\" i 1), :]))"]
    (assert (= "int x;\n" (compiler/compile-source (compiler/dialect :c) source)))
    (assert (= "xs[:, (i + 1), :]\n" (compiler/compile-source (compiler/dialect :py) source))))
  (doseq [kind [:c :cpp :m :mm :h]]
    (assert (= '[(deref p) (addr row) **] (read-forms "*p &row **" kind)))
    (assert (= '[(deref (find-ptr x)) (addr (get xs i)) (deref (deref p))]
               (read-forms "#*(find-ptr x) #&(get xs i) **p" kind)))
    (assert (= '[(* (f) x) (& Frame) (** T) addr] (read-forms "(*(f) x) (& Frame) (** T) addr" kind)))
    (doseq [bad ["#**(x)" "#&" "#*p" "#* *p" "#&view.x" "(addr x)" "(deref p)"]]
      (assert (fails? #(read-forms bad kind)) [bad kind])))
  (doseq [bad ["#*args" "#**opts" "#* obj.items" "#* *args"]]
    (assert (fails? #(read-forms bad :py)) bad))
  (let [branches "#?(:c **p :py **opts)"]
    (assert (= '[(deref (deref p))] (read-forms branches :c)))
    (assert (= '[(py/kwargs opts)] (read-forms branches :py))))
  (let [branches "#?(:c #*(find-ptr x) :py #*(items) :cpp #&(get xs i) :m #[obj :draw])"]
    (assert (= '[(deref (find-ptr x))] (read-forms branches :c)))
    (assert (= '[(py/spread (items))] (read-forms branches :py)))
    (assert (= '[(addr (get xs i))] (read-forms branches :cpp))))
  (assert (= '[(py/kwargs (opts))] (read-forms "#?(:py #**(opts) :c &x)" :py)))
  (doseq [kind [:glsl :metal :swift :js :lua :java :cs]]
    (assert (fails? #(read-forms "#*(items)" kind))))
  (doseq [kind [:glsl :metal :swift]]
    (assert (= '[*p &row] (read-forms "*p &row" kind))))
  (let [swift (compiler/load-language "swift")]
    (doseq [token ["*p" "&row" "1f" "1.0L" ".5" "42UL" "0xFFu"]]
      (assert (fails? #(compiler/compile-source swift (str "(defn f: int [] " token ")"))) token)))
  (assert (= ["0xFF" "012" "-2" "1.25" "1e-3"]
             (mapv :text (read-forms "0xFF 012 -2 1.25 1e-3" :swift))))
  (assert (= [nil "u" "f" ""] (mapv :suffix (read-forms "0xFF 0xFFu -2F .5" :glsl))))
  (doseq [literal ["1ULL" "42uLL" "1L" "1e-2L"]]
    (assert (fails? #(read-forms literal :glsl)) literal))
  (doseq [kind [:c :cpp :m :mm :h :metal]]
    (let [numbers (read-forms "0xFF 0xFFu 42uLL -2F .5 1e-2L" kind)]
      (assert (= ["0xFF" "0xFFu" "42uLL" "-2.0F" ".5" "1e-2L"] (mapv :text numbers)))
      (assert (= [nil "u" "ull" "f" "" "l"] (mapv :suffix numbers)))))
  (assert (= '[(deref p)] (read-forms "#?(:swift value :c *p)" :c)))
  (assert (= "1.0" (:text (first (read-forms "#?(:swift 1.0 :c 1f)" :swift)))))
  (assert (fails? #(read-forms "#?(:swift 1f :c 1)" :c)))
  (let [source "#?(:c (get-width window) :m #[window :width])"]
    (assert (= '[(get-width window)] (read-forms source :c)))
    (assert (= '[(objc/send window :width)] (read-forms source :m))))
  (assert (= '[(objc/selector :width) (objc/send window :width)]
             (read-forms "#?@(:m [#[:width] #?(:m #[window :width] :c fallback)])" :m)))
  (doseq [[kind source] [[:c "#[position]"]
                         [:metal "#?(:c ^{:metal \"position\"} x :metal y)"]
                         [:c "#[window :width]"] [:cpp "#[:width]"] [:c "@\"name\""]
                         [:swift "##(include \"x.h\")"] [:glsl "L\"x\""]
                         [:metal "##(version 300 es)"] [:c "##(extension GL_EXT_example :enable)"]
                         [:glsl "##(import \"x.h\")"] [:glsl "(pp/version 300 es)"]
                         [:m "#?@(:c [#[window :width]] :m [ok])"]
                         [:m "#?(:m (f #?(:m ok :c #[x :width])))"]
                         [:c "#?(:m #[x :width]) #[y :width]"]]]
    (assert (fails? #(read-forms source kind)) source))
  (let [header "(ns demo {:outputs [:m :c]})\n"
        shared "(defn width: int [] #[window :width])"
        error (try (compiler/read-module (str header shared)) nil
                   (catch clojure.lang.ExceptionInfo e e))]
    (assert (= [2 (inc (str/index-of shared "#["))] ((juxt :row :col) (ex-data error))))
    (assert (str/includes? (ex-message error) ":c")))
  (let [source "(ns demo {:outputs [:m :c]})\n(defn width: int [] #?(:m #[w :width] :c (width-of w)))"
        {:keys [forms]} (compiler/read-module source)]
    (assert (= '(objc/send w :width) (last (first (:m forms)))))
    (assert (= '(width-of w) (last (first (:c forms))))))
  (let [[p address & more] (read-forms "  *p &view->eye.x (* x y) (* float) (& Frame)")]
    (assert (= '(deref p) p))
    (assert (= '(addr view->eye.x) address))
    (assert (= '((* x y) (* float) (& Frame)) more))
    (assert (= [3 4 5] [(:col (meta p)) (:col (meta (second p))) (:end-col (meta p))])))
  (assert (= '["*p &x" (set! (deref out) (addr frame))]
             (read-forms "\"*p &x\" ; *ignored\n(set! *out &frame)")))
  (let [[form] (read-forms
                 "; skip ##(when OFF ...) 2f\r\n  ##(when A\n      ##(if B (draw) (hide)))")]
    (assert (= '(pp/when A (pp/if B (draw) (hide))) form))
    (assert (= {:row 2 :col 3 :end-row 3 :end-col 30} (meta form)) (meta form))
    (assert (= 7 (:col (meta (last form))))))
  (let [literal (first (read-forms "  @\"a\\\"b\"" :m))]
    (assert (= "a\"b" (:text literal)))
    (assert (= 3 (:col (meta literal)))))
  (let [[message] (read-forms "; #[ignored label]\n  #[#[a :device] :bind (get xs i)]" :m)]
    (assert (= '(objc/send (objc/send a :device) :bind (get xs i)) message))
    (assert (= {:row 2 :col 3} (select-keys (meta message) [:row :col])))
    (assert (= 5 (:col (meta (second message))))))
  (let [[name arg data] (read-forms "(^ flags 1), cam->view.x {:values [0x1f +1 -2 1e3 true false 012 -0x20]}")]
    (assert (and (= (symbol "^") (first name)) (not (:constructor (meta name))) (= 1 (:col (meta name)))))
    (assert (= 'cam->view.x arg))
    (assert (= ["0x1f" "+1" "-2" "1e3" "true" "false" "012" "-0x20"]
               (mapv #(or (:text %) (str %)) (:values data)))))
  (assert (= ["a\n\";#(when X)\\\t" (symbol "std::move") '/]
             (read-forms "\"a\\n\\\";#(when X)\\\\\\t\" std::move /")))
  (assert (= ["-0.0f" "1.234567890123456789F" "1e-05f"]
             (mapv :text (read-forms "-0f,1.234567890123456789F 1e-05f"))))
  (doseq [[source col] [["@foo" 1] ["@\"open" 1] ["*1" 1] ["&1" 1] ["&&View" 1]
                        ["(x" 1] ["#[x" 1] ["#[x)" 4] ["(objc/send x :length)" 2]
                        ["(objc/selector count)" 2] ["[x)" 3] ["{:x}" 1] ["{:a 1 :a 2}" 1]
                        ["\"open" 1] ["\"\\z\"" 1] ["##()" 1] ["##(foo 2)" 1]
                        ["#(include \"a.h\")" 1] ["#()" 1] ["#(foo 2)" 1]
                        ["#pp (when A (draw))" 1] ["#=(eval 1)" 1]
                        ["0x10000000000000000ULL" 1] ["18446744073709551616ULL" 1]
                        ["09ULL" 1] ["1.0ULL" 1] ["0x" 1] ["09" 1] ["-1e" 1] ["1.0ff" 1] ["1e999" 1] ["1/2" 1]]]
    (assert (try (read-forms (str "; comment\r\n" source)) false
                 (catch clojure.lang.ExceptionInfo e
                   (= {:row 2 :col col} (select-keys (ex-data e) [:row :col])))) source)))

(defn float-tests []
  (let [forms (read-forms
                "(defn sample: float [x: float]
  (fminf 1 (clo/infix \"/\" (fabsf x) 0.5f)))")
        code (compiler/emit :c forms {})]
    (assert (str/includes? code "return fminf(1, (fabsf(x) / 0.5f));"))
    (let [[s name x y z after] (read-forms
                                 "\" 0.25f \" gain-1f -0.0f 1f 1.25e-3F after ; 2f\n")]
      (assert (= [" 0.25f " 'gain-1f "-0.0f" "1.0f" "1.25e-3F"]
                 [s name (:text x) (:text y) (:text z)]))
      (assert (= 37 (:col (meta after))) (meta after)))
    (assert (try (read-forms "(defn f: float [] 0.5M)") false
                 (catch clojure.lang.ExceptionInfo _ true)))))

(defn literal-binding-tests []
  (doseq [[target result short explicit]
          [[:c "float" "(decl [x = -0.0f]) x" "(decl [x: float = -0.0f]) x"]
           [:c "bool" "(decl [x = false]) x" "(decl [x: bool = false]) x"]
           [:c "float" "(decl [x | const = 1f]) (decl [y: float | const = x]) y" "(decl [x: float | const = 1f]) (decl [y: float | const = x]) y"]
           [:c "double" "(decl [x | const = 1e-5]) x" "(decl [x: double | const = 1e-5]) x"]]]
    (let [emit #(compiler/emit target (read-forms (str "(defn f: " result " [] " % ")")) {})]
      (assert (= (emit explicit) (emit short)) short)))
  (doseq [[token type] [["0xFF" "int"] ["077u" "unsigned"] ["1L" "long"] ["2ul" "unsigned long"]
                        ["3ll" "long long"] ["4LLU" "unsigned long long"] ["1.25L" "long double"]
                        ["1e-5" "double"] [".5F" "float"]]]
    (let [code (compiler/emit :c (read-forms (str "(decl [x = " token "])")) {})]
      (assert (str/includes? code (str type " x = " token ";")) code)))
  (let [forms (read-forms "(defn f: double [] (decl [x | const = 0.5]) x)")]
    (doseq [[target type] [[:c "double"] [:glsl "float"]]]
      (assert (str/includes? (compiler/emit target forms {}) (str type " x = 0.5;")))))
  (doseq [target [:glsl :metal]]
    (let [forms (read-forms "(defn f: float [] (decl [x = 0.5]) x)")]
      (assert (str/includes? (compiler/emit target forms {}) "float x = 0.5;"))))
  (let [code (compiler/emit :c (read-forms
                                "(defn f: void [count: size_t] (decl [x: auto = (compute)])
                                   (dotimes [i 8U j 4 k count] (use x i j k)))") {})]
    (doseq [fragment ["auto x = compute();" "unsigned i = 0; i < 8U" "int j = 0; j < 4" "int k = 0; k < count"]]
      (assert (str/includes? code fragment) code))))

;;——————————————————————————————————————————————————————————————————————————————
;; Dependencies and directives
;;——————————————————————————————————————————————————————————————————————————————

(defn dependency-tests []
  (assert (= "#define ENTRY fn_12\n#define OFFSET 0x00a0u\n#define ENABLED 1\n#define OPTION \"NAME\"\n"
             (compiler/emit :c (read-forms
                                 "##(define ENTRY fn-12) ##(define OFFSET 0x00a0u)
                                  ##(define ENABLED 1) ##(define OPTION \"NAME\")") {})))
  (let [emit #(compiler/compile-module
                (compiler/read-module
                  (str "(ns test.h {:outputs [:h]} " % ")\n"
                       "(defn f: void [] (set! out (clo/infix \"+\" counter unlisted)))"))
                "test.h.clo" {:standalone true})]
    (assert (= (emit "") (emit "(:globals [\"a.h\" :reads [counter]])")
               (emit "(:globals [\"b.c\" :writes [out]])")
               (emit "(:globals [\"a.h\" :reads [counter unused] :writes [counter]]
                                [\"b.c\" :writes [out]])")))
    (let [compile-header #(compiler/compile-module
                            (compiler/read-module
                              (str "#clo {:langs [:h] :globals " % "}\n"
                                   "(defn f: void [] (set! out (clo/infix \"+\" counter unlisted)))"))
                            "test.h.clo" {:standalone true})]
      (assert (= (emit "") (compile-header "[[\"a.h\" :reads [counter]] [\"b.c\" :writes [out]]]")))
      (doseq [bad ["nil" "[]" "{}" "[[\"a.h\" :reads [host/x]]]" "[[\"a.h\" :writes x]]"]]
        (assert (fails? #(compile-header bad)) bad)))
    (doseq [bad ["(:globals)" "(:globals [host :reads [x]])" "(:globals [\"\" :reads [x]])"
                 "(:globals [\"a.h\"])" "(:globals [\"a.h\" :reads x])"
                 "(:globals [\"a.h\" :writes [host/x]])" "(:globals [\"a.h\" :reads (decl [x: int])])"
                 "(:globals [\"a.h\" :reads [x] :reads [y]])" "(:globals [\"a.h\" :uses [x]])"
                 "(:globals [\"a.h\" :reads [x]]) (:globals [\"b.h\" :writes [y]])"]]
      (assert (try (emit bad) false (catch clojure.lang.ExceptionInfo _ true)) bad)))
  (let [emit #(compiler/emit :c (read-forms
                                 (str "##(include \"host.h\"" % ")\n"
                                      "(defn f: int [] (unlisted (lookup)))"))
                             {:include-paths {"host.h" "../host.h"}})
        bare (emit "")]
    (assert (str/includes? bare "#include \"../host.h\""))
    (assert (= bare (emit " :refer [lookup unused]"))))
  (doseq [form ["##(include :system \"old.h\")" "##(include :<>)" "##(include :<> \"../other.h\")"
                "##(include :<> \"bad.h\" :unknown [])" "##(include :other \"host.h\")"
                "##(define FOO 1 2)" "##(define FOO (clo/infix \"+\" 1 2))" "#[include \"host.h\"]" "##(include \"host.h\" :refer [1])"]]
    (assert (try (compiler/emit :c (read-forms (str "\n  " form " (defn f: int [] 0)")) {}) false
                 (catch clojure.lang.ExceptionInfo e
                   (= {:row 2 :col 3} (select-keys (merge (meta (:form (ex-data e))) (ex-data e)) [:row :col])))) form))
  (doseq [bad ["(pp/when X (f))" "(include \"host.h\")"]]
    (assert (try (compiler/emit :c (read-forms (str bad " (defn f: int [] 0)")) {}) false
                 (catch clojure.lang.ExceptionInfo _ true)) bad)))

;;——————————————————————————————————————————————————————————————————————————————
;; Invalid programs
;;——————————————————————————————————————————————————————————————————————————————

(defn negative-tests []
  (doseq [[target body] [[:c "(decl [x = (sin 1.0)]) x"]
                         [:c "(decl [x = (clo/infix \"+\" 1.0 2.0)]) x"]
                         [:c "(decl [x | const = 1.0]) (decl [y | const = x]) y"]
                         [:glsl "(decl [x | const = (sin 1.0)]) x"]]]
    (let [forms (read-forms (str "(defn f: double [] " body ")"))]
      (assert (try (compiler/emit target forms {}) false
                   (catch clojure.lang.ExceptionInfo e
                     (str/includes? (ex-message e) "Expected name: type value"))) body)))
  (doseq [bad ["##(import :<>)"
               "##(import \"a.h\" :refer [1])"
               "(pp/import \"a.h\")"
               "(defn f: int [] (import 1))"
               "(defn f: int [x: (> float)] 0)"
               "(defn f: int [x: (> float unknown *)] 0)"
               "(defn f: int [x: (> float [])] 0)"
               "(defn f: int [x: *float] 0)"
               "(defn f: int [x: &View] 0)"
               "(defn f: int [x: View&&] 0)"
               "(defn f: int [x: **int] 0)"
               "(defn f: int [x: (const View&)] 0)"
               "(defstruct Test [x: [float& 2]])"
               "(defn f: (* View&) [] 0)"
               "(using Bad: (& View&))"
               "(decl f: void& [])"
               "(decl f: (const View&) [])"
               "(defn f: int [x: (> float View*)] 0)"
               "(using BadSlot: (* (objc/strong int)))"
               "(using BadSlot: (* (objc/strong id id)))"
               "##(when TEST (defn f: int [] 0))"
               "(using Wrong: 123)"
               "(_Static_assert true)"
               "(using Old int)"
               "(cpp/namespace 42 (decl [scale | inline = 1.0]))"
               "(cpp/namespace empty)"
               "(typedef Old int)"
               "(using Bad: int extra)"
               "(defn f: void [] (cpp/new))"
               "(defn f: void [x: (std::array float :size)] (return))"
               "(defn ^int f [^int x] x)"
               "(defn f: int [] (call handlers))"
               "(defn f: int [] (call handlers [0]))"
               "(defn f: int [] (call-in handlers []))"
               "(defn f: int [] (call-in handlers 0))"
               "(defn f: int [] ((get handlers 0) 1))"
               "(defn call-in: int [] 0)"
               "(defn ^void f [^{:tag ints :length 4} out] (set! out 0 1))"
               "(defn f: int [] [^int x = 1] x)"
               "##(include \"extra.h\" [other 2]) (defn f: int [] 0)"
               "##(include \"extra.h\" :only [x]) (defn f: int [] 0)"
               "##(include \"extra.h\" :refer x) (defn f: int [] 0)"
               "##(include \"extra.h\" :refer (decl [x: int])) (defn f: int [] 0)"
               "##(include \"extra.h\" :refer [host/x]) (defn f: int [] 0)"
               "##(include \"extra.h\" :refer [x] :refer [y]) (defn f: int [] 0)"
               "(defn f: int [p: (* [:const camera = extra])] 1)"
               "(defn f: void [p: (* (typedef Pair extra))] (return))"
               "(defn f: void [p: (* (typedef Pair))] (return))"
               "(defn f: void [p: (> Pair typedef *)] (return))"
               "(defn f: void [p: (typedef Pair)] (return))"
               "(defn f: int [a: [int 3]] (aget a 0))"
               "(defn f: void [a: [int 3]] (aset a 0 1))"
               "(defn f: int [a: [int 3]] (get a [0]))"
               "(defn f: int [a: [int 3]] (get a 0 1))"
               "(defn f: int [a: [int 3]] (get-in a []))"
               "(defn f: int [a: [int 3]] (get-in a 0))"
               "(defn f: void [a: [int 3]] (set-in! a [0]))"
               "(defn f: void [a: [int 3]] (set-in! a [] 1))"
               "(defn f: void [a: [int 3]] (set! a 0 1 2))"
               "(defn f: void [out: [int 0]] (set! out 0 1))"
               "(defn f: int [] (decl [a: [int 2] = [1]]) (get a 0))"
               "(defn f: int [] (decl [a: [int 2 2] | static = [[1] [2 3 4]]]) 1)"
               "(decl [a: [int 2 2] | static = [[1] [2 3 4]]])"
               "(defn f: int [] (decl [a: [int 2 0] | static = [[] []]]) 1)"
               "(defn f: int [a: (* [int])] 1)"
               "(defn f: void [] (dotimes [i: int, (break)] (break)))"
               "(defn f: void [out: [int n]] (set! out 0 1))"
               "(defn f: int [] (decl [p: (struct a) = (init [1] : (struct a b))]) p.x)"
               "(defn f: int [x: Flags] (| x 1 2))"
               "(defn f: int [] (<< 2))"
               "(defn f: int [] (f 1))"
               "(defn f [x: float] x)"
               "(defn f [x: int, -> int] x)"
               "(defn f: int [x: int, -> int] x)"
               "(defn f: int 0)"
               "(decl [f | extern [-> int]]) (defn g: int [] 0)"
               "(defn f: void [] (dispatch (objc/block [-> void] (work))))"
               "(defn f: int [] (test (cpp/lambda [-> bool] true)))"
               "(defn f: int [] (decl [x = (external)]) x)"
               "(defn f: int [] host/bad-argument)"
               "(defn f: int [] (invalid..ns/name))"
               "(defn f: int [] (later)) (defn later: int [] 1)"
               "(defn f: int [] 1) (defn g: int [] (f 1))"
               "(defn f: int [] (min (return) 1))"
               "(defn f: float [x: (typedef A B)] x.a)"
               "(defn f: int [p: (> sample struct *)] (decl [y = p->field]) y)"
               "(defn f: int [p: (> sample struct *)] p->)"
               "(defn f: int [p: (> sample struct *)] p..value)"
               "##(include \"table.h\" [table: int, 2]) (defn f: int [] 0)"
               "(defn f: void [my-table: [(const int) 2]] (set! my_table 0 1))"
               "(defn f: void [out: [int]] (set! out 0 1))"
               "(defn f: void [] (case 1))"
               "(defn f: void [] (case 1 2 (return) 2 (return)))"
               "(defn f: void [] (case 1 2, 3 (return) 3 (return)))"
               "(defn f: void [] (case 1 2, 3))"
               "(defn f: void [] (case 1 2,, 3 (return)))"
               "(defn f: void [] (case 1 (clo/infix \"+\" 1 2) (return)))"
               "(decl [x = 2147483648])"
               "(defn f: void [] (dotimes [i -1] (break)))"
               "(defn f: void [] (dotimes [i 1 j] (break)))"
               "(defn f: void [] (dotimes [i 1 j 0] (break)))"
               "(defn f: void [] (dotimes [a-b 1 a_b 2] (break)))"
               "(defn f: void [j: int] (dotimes [i 1 j 2] (break)))"
               "(defstruct point []) (defn f: int [] 0)"
               "(defstruct point [a-b: float, a_b: int]) (defn f: int [] 0)"
               "(defstruct point [x :]) (defn f: int [] 0)"
               "(defn f: int [] (decl [x: void | static]) 0)"
               "(defn f: int [] (cast int 1))"
               "(defn f: int [] (cast 1 :as int))"
               "(defn f: int [] (cast 1 : int extra))"
               "(decl f: void | extern [a: int, a: int]) (defn g: int [] 0)"
               "(decl [f | extern [x: int]]) (defn g: int [] 0)"
               "(decl [a: int | extern 2])"
               "(defn f: int {:fn-prefix \"bad\"} [] 1)"
               "(defn f: int {:typo API} [] 1)"
               "(defn f: int [] (decl [a: [int (clo/infix \"+\" 2 3)]]) 0)"
               "(decl [x: int | static constexpr]) (defn f: int [] x)"
               "(static_assert) (defn f: int [] 1)"
               "(static_assert true false) (defn f: int [] 1)"
               "(enum A A) (defn f: int [] A)"
               "(enum [A 1] A)"
               "(enum [A])"
               "(defn f: void [] #[])"
               "(defn f: void [] #[enc])"
               "(defn f: void [] (objc/synchronized lock))"
               "(defn f: int [] (objc/synchronized lock (run)))"
               "(defn f: void [] (objc/autoreleasepool))"
               "(defn f: int [] (objc/autoreleasepool (run)))"
               "(defn f: int [] (objc/bridge id))"
               "(defn f: id [p: (* void)] (objc/bridge id p))"
               "(defn f: id [p: (* void)] (objc/bridge p :as id))"
               "(defn f: SEL [] #[:bind value])"
               "(defn f: SEL [] #[:bind _ :atIndex])"
               "(defn f: SEL [] #[:bind _ & value])"
               "(defn f: SEL [] #[:bad-name])"
               "(defn f: SEL [] #[:bind :atIndex])"
               "(defn f: void [] #[enc :count & 1])"
               "(defn f: void [] #[enc :bind 1 &])"
               "(defn f: void [] #[enc :bind 1 & 2 & 3])"
               "(defn f: void [] #[enc bind])"
               "(defn f: void [] #[enc bind 1])"
               "(defn f: void [] #[enc :bind 1 :atIndex])"
               "(defn f: void [] #[enc :bind 1 atIndex 2])"
               "(defn f: void [] #[enc :not-valid 1])"
               "(defn f: void [] #[enc :not-valid])"
               "(defn f: int [state: (& void)] 0)"
               "(defn f: void [] (doseq [x items] (visit x)))"
               "(defn f: int [state: (& Foo Bar)] 0)"
               "(enum [A 1 2])"
               "(defstruct (typedef int) [x: int])"
               "##(include \"../other.h\") (defn f: int [] 1)"]]
    (let [input (str "(ns test.h {:outputs [:h]}) ##(include \"table.h\") " bad)]
      (assert (try (compiler/compile-module (compiler/read-module input) "test.h.clo" {:standalone true})
                   false
                   (catch clojure.lang.ExceptionInfo _ true)) bad)))
  (doseq [body ["(if (clo/infix \"<\" 1 2) (return 1)) 0"
                "(decl [i: void]) 0" "(decl [i: (const int extra)]) 0"
                "(decl [a: int | const = 1]) (decl [b: float | const =]) a"
                "[^int i: int = 1] i" "(break) 0" "(continue) 0"
                "(decl [i: int = 0]) (decl [i: int = 2]) i"
                "(while 1) 0" "(if 1 2) 0"
                "(decl [i: int = 0]) (when (clo/infix \"<\" i 1) (break)) i"]]
    (assert (try (compiler/emit :c (read-forms (str "(defn f: int [] " body ")")) {})
                 false
                 (catch clojure.lang.ExceptionInfo _ true)) body))
  (doseq [[target input] [[:glsl "(defn f: double [a: (* [double 2])] 1.0)"]
                          [:glsl "(defn f: double [v: vec2] (v.x))"]
                          [:glsl "(defn f: double [] (call-in handlers [0]))"]
                          [:glsl "(defn f: double [v: vec2] (.x v))"]
                          [:glsl "(defn f: double [v: vec2] (.y v))"]
                          [:glsl "(defn f: double [p: (typedef Rotation)] p.x)"]
                          [:glsl "(defn f: (struct point) [x: (struct point)] x)"]
                          [:m "(objc/deftype Box: Base [i: int] (:get : int [] i))"]
                          [:m "(objc/implementation Box (set: void [x: int, y: int] (return)))"]
                          [:c "(defn f: void [] (asm \"nop\"))"]
                          [:c "(defn f: void [] (__asm__))"]
                          [:c "(defn f: void [] (__asm__ x))"]
                          [:c "(defn f: void [] (__asm__ :volatile))"]
                          [:c "(defn f: void [] (__asm__ \"nop\" \"nop\"))"]
                          [:c "(defn f: void [] (__asm__ :volatile \"\" \"\"))"]
                          [:glsl "(decl [x: \"\"])"]
                          [:glsl "(decl [x: \"in vec3; out vec4\"])"]
                          [:glsl "(decl [x: \"uniform float[3]\"])"]
                          [:glsl "(decl [x: float*])"]
                          [:c "(decl [x: int | static 1])"]
                          [:c "(defn f: int [x-y: int] (decl [x_y = 1]) x_y)"]
                          [:glsl "(defn f: double [state: (* flex-endpoint)] state->progress)"]
                          [:c "(defn f: double [x: double] (decl [a-b: double | const = x]) (decl [a_b: double | const = x]) x)"]
                          [:c "(defn f: double [x: double] (set! x) x)"]]]
    (assert (try (compiler/emit target (read-forms input target) {})
                 false
                 (catch clojure.lang.ExceptionInfo _ true))
            (str "Accepted invalid source " input))))

;;——————————————————————————————————————————————————————————————————————————————
;; Projects and independent outputs
;;——————————————————————————————————————————————————————————————————————————————

(defn project-tests [dir]
  ;; The tool and the project can be installed in unrelated directories.
  (let [root (fs/create-dirs (fs/path dir "sample project"))
        src (fs/create-dirs (fs/path root "lib"))
        config (fs/file root "clo.edn")
        invoke (fn [cwd & args]
                 (apply p/shell {:dir cwd :shutdown p/destroy :out :string :err :string :continue true}
                        "bb" "--config" (str (file "bb.edn")) "generate" args))]
    (spit config "{:demo {:roots [\"lib\"]
                         :modules {\"lib/count.h.clo\" {:guard \"DEMO_COUNT\" :previous-section \"lib/old.h.clo\"}}}}")
    (fs/create-dirs (fs/path src "_clo"))
    (spit (fs/file src "_clo/count.h") "// Generated by Clothe from lib/old.h.clo\n")
    (spit (fs/file src "count.h.clo") "(ns count.h {:outputs [:h]}) (defn count-items: int [] 3)")
    (spit (fs/file src "example.clo")
          "(ns example {:outputs [:h :glsl]})
           (defn between: #?(:h Point :glsl vec2) [x: double]
             (#?(:h lerp :glsl mix) (#?(:h point :glsl vec2) x x) (#?(:h point :glsl vec2) x x) x))")
    (doseq [ext ["h" "glsl"]]
      (spit (fs/file src (str "example." ext ".in")) "#include_clo \"lib/example.clo\"\n"))
    (let [result (invoke root "demo")]
      (assert (zero? (:exit result)) (:err result)))
    (assert (zero? (:exit (invoke dir "--config" (str config) "--check"))))
    (let [output #(slurp (fs/file src "_clo" %))]
      (assert (str/includes? (output "count.h") "#ifndef DEMO_COUNT"))
      (assert (str/includes? (output "example.h") "Point between(double x)"))
      (assert (str/includes? (output "example.h") "lerp(point(x, x), point(x, x), x)"))
      (assert (str/includes? (output "example.glsl") "mix(vec2(x, x), vec2(x, x), x)")))
    ;; Only an exact former header section can give way to a standalone source.
    (let [output (fs/file src "_clo/render.m")
          module (fs/file src "render.m.clo")]
      (spit module "(ns render.m {:outputs [:m]}) (defn main: int [] 0)")
      (doseq [origin ["other/render.h.clo" "lib/render.h.clo.bak"]]
        (let [text (str "// Generated by tools/clothe/generate.clj from " origin "\n")]
          (spit output text)
          (assert (str/includes? (:err (invoke root)) "Refusing to replace"))
          (assert (= text (slurp output)))))
      (spit output "// Generated by tools/clothe/generate.clj from lib/render.h.clo\n")
      (assert (zero? (:exit (invoke root))))
      (assert (str/includes? (slurp output) "int main(void)")))
    (spit config "{:demo {:roots [\"../outside\"]}}")
    (assert (str/includes? (:err (invoke root)) "project-relative"))))

(defn independent-output-tests []
  (let [body "#?@(:h [(typedef Count: unsigned)
                      (decl [count: Count | static = 1U])]

                  :glsl [(glsl/precision highp float)
                         (decl [gain: \"uniform float\"])]

                  :metal [(decl [gain: float | constant = 1.0f])])
              (defn adjust: float [x: float]
                (decl [y: float = (clo/-> x (scale #?(:h count :glsl gain :metal gain)) (offset 2.0))])
                y)"
        compile-outputs (fn [outputs]
                          (let [source (str "(ns example {:outputs " outputs "}) " body)]
                            (compiler/compile-module (compiler/read-module source) "example.clo" {})))]
    (doseq [{:keys [kind code]} (compile-outputs [:h :glsl :metal])]
      (assert (= code (:code (first (compile-outputs [kind])))) kind)
      (assert (str/includes? code (if (= kind :h)
                                    "offset(scale(x, count), 2.0)"
                                    "offset(scale(x, gain), 2.0)")) code))))

;;——————————————————————————————————————————————————————————————————————————————
;; Shader composition and targets
;;——————————————————————————————————————————————————————————————————————————————

(defn shader-composition-tests []
  (let [glsl (compiler/dialect :glsl)
        metal (compiler/dialect :metal)
        c (compiler/dialect :c)
        emit compiler/compile-source
        local (fn [args] (str "(defn f: void [] (decl [p: " args "]) (return))"))]
    ;; Pointers require the handler even when the enclosing type is an array.
    (doseq [args ["int*" "int* = q" "(* int)" "(> int *)" "(* (fn: int []))"
                  "[(* int) 2]" "(const (* int))"]]
      (assert (re-find #"\*(?:const )?p" (emit c (local args))) args)
      (doseq [language [glsl metal (assoc c :type-handlers (:type-handlers metal))]]
        (assert (fails? #(emit language (local args))) args)))
    (doseq [source [(local "\"float *\"") "(decl [p: int*])"
                    "(defn f: int* [] q)" "(defn f: void [p: int*] (return))"
                    "(defn f: void [] (decl [p: (> int * const) = q]) (return))"
                    "(defn f: void [] (decl [x = 1ULL]) (return))"]]
      (assert (fails? #(emit glsl source)) source))
    (assert (str/includes? (emit glsl (local "[float 2]")) "float p[2];"))
    (assert (str/includes? (emit metal "(defn f: void [p: \"device Pair *\"] (return))")
                           "device Pair * p"))
    (doseq [kind [:glsl :metal :h]]
      (assert (fails? #(emit (compiler/dialect kind) "(defn f: void | (__attribute__ constructor) [] (return))"))))
    (assert (str/includes? (emit c "(defn f: void | (__attribute__ constructor) [] (return))")
                           "__attribute__((constructor))"))))

(defn shader-target-tests []
  (let [emit #(compiler/compile-source (compiler/dialect %1) %2)]
    (assert (str/includes? (emit :c "(defn precision: int [] 6)
                                    (defn digits: int [] (precision))")
                           "return precision();"))
    (assert (str/includes? (emit :glsl "##(when (defined GL_ES) (glsl/precision mediump float))
                                       (decl [uv: \"in vec2\"])")
                           "precision mediump float;"))
    (assert (= "#if (__VERSION__ >= 130)\n#define textureCube texture\n#endif\nuniform float gain;\n"
               (emit :glsl "##(when (clo/infix \">=\" __VERSION__ 130) ##(define textureCube texture))
                            (decl [gain: \"uniform float\"])")))
    (assert (fails? #(emit :glsl "(precision highp float) (decl [uv: \"in vec2\"])"))))
  (let [source "(ns shader {:outputs [:glsl :metal]})
                (decl [k: float | #?(:glsl const :metal constant) = 1.0])
                (defn f: float [x: float] (#?(:glsl atan :metal atan2) x k))"
        [glsl metal] (compiler/compile-module (compiler/read-module source) "shader.clo" {:standalone true})]
    (assert (= "shader.glsl" (:filename glsl)))
    (assert (= "shader.metal" (:filename metal)))
    (assert (str/includes? (:code glsl) "const float k = 1.0;"))
    (assert (str/includes? (:code metal) "constant float k = 1.0;"))
    (assert (str/includes? (:code glsl) "return atan(x, k);"))
    (assert (str/includes? (:code metal) "return atan2(x, k);")))
  (let [compile-one (fn [source]
                      (first (compiler/compile-module (compiler/read-module source) "shader.clo" {})))
        metal "(ns shader {:outputs [:metal]}) "
        {:keys [filename code]}
        (compile-one (str metal
                          "##(include :<> \"metal_stdlib\")
                           ##(_include \"adapter.metal\")
                           (defstruct V [pos: float4 #[position]])
                           (defn sampleColor: float4 | fragment [v: V #[stage_in],
                                                                 tex: <texture2d float> #[(texture 0)]]
                             (tex.read (uint2 v.pos.xy)))"))]
    (assert (= "shader.metal" filename))
    (let [emit #(compiler/compile-source (compiler/dialect :metal) (str % " (defn f: int [] 0)"))
          source "#?(:metal (defstruct V [p: float4 #[position] #[invariant]])
                     :m (defn draw: void [] #[obj :draw]) :py (get a #[:, 2]))"]
      (assert (str/includes? (emit source) "float4 p [[position]] [[invariant]];"))
      (doseq [fields ["#[position] p: float4" "p #[position] : float4" "p: float4 #[]"
                      "p: float4 #[(texture -1)]" "p: float4 #[(texture 1 2)]"
                      "p q: float4 #[position]" "p: float4 #[\"position\"]"]]
        (assert (fails? #(emit (str "(defstruct V [" fields "])"))) fields)))
    (doseq [part ["#include <metal_stdlib>" "#_include \"adapter.metal\""
                  "float4 pos [[position]];" "fragment float4 sampleColor(V v [[stage_in]]"
                  "texture2d<float> tex [[texture(0)]]" "return tex.read(uint2(v.pos.xy));"]]
      (assert (str/includes? code part) code))
    (assert (str/includes? (:code (compile-one "(ns shader {:outputs [:glsl]})
                                                (defn f: double [x: double] (abs x))"))
                           "double f(double x)"))
    (doseq [source [(str metal "##(_include :<> \"adapter.metal\") (defn f: void [] (return))")
                    (str metal "##(_include \"guide.glsl\") (defn f: float [] 0.0)")
                    (str metal "##(include \"guide.glsl\") (defn f: float [] 0.0)")
                    "(ns shader {:outputs [:glsl]}) ##(_include \"guide.metal\") (defn f: float [] 0.0)"
                    "(ns host {:outputs [:c]}) ##(_include \"shader.glsl\") (defn f: int [] 0)"
                    (str metal "(defstruct V [^{:metal \"texture(0)]]\"} pos: float4])")
                    "(ns shader {:outputs [:glsl]}) (defn f: float [x: float #[position]] x)"
                    "(ns shader {:outputs [:metal :glsl]}) (defn f: float [] (discard))"]]
      (assert (try (compile-one source) false (catch clojure.lang.ExceptionInfo _ true))))))

;;——————————————————————————————————————————————————————————————————————————————
;; Conditionals and member access
;;——————————————————————————————————————————————————————————————————————————————

(defn cond-tests []
  (let [emit #(compiler/emit :c (read-forms %) {})]
    (assert (= (emit "(defn f: int [x: int] (cond (clo/infix \"<\" x 0) -1 (clo/infix \">\" x 0) 1 :else 0))")
               (emit "(defn f: int [x: int] (if (clo/infix \"<\" x 0) -1 (if (clo/infix \">\" x 0) 1 0)))")))
    (assert (= (emit "(defn f: void [x: int] (cond (clo/infix \"<\" x 0) (a) (clo/infix \">\" x 0) (b)))")
               (emit "(defn f: void [x: int] (if (clo/infix \"<\" x 0) (a) (when (clo/infix \">\" x 0) (b))))")))
    (doseq [body ["(cond)" "(cond true 1)" "(cond :else 1 true 2)" "(cond true 1 :else)"]]
      (assert (try (emit (str "(defn f: int [] " body ")")) false
                   (catch clojure.lang.ExceptionInfo _ true))))))

(defn decl-tests []
  (let [emit #(compiler/compile-source (compiler/dialect %1) %2)]
    (doseq [[kind source]
            [[:c "(decl)"]
             [:c "(decl [])"]
             [:c "(decl x: int)"]
             [:c "(decl x: int = 1)"]
             [:c "(decl [x: int] [y: int])"]
             [:py "(decl [x y] = pair)"]
             [:c "(decl [x: = 1])"]
             [:c "(decl [x: int | const const = 1])"]
             [:c "(decl [x: int | static | const = 1])"]
             [:c "(decl [x: int :static = 1])"]
             [:c "(decl [x: int | :static = 1])"]
             [:swift "(defclass X [x: Int :private :var])"]
             [:java "(defclass X (run: void :public []))"]
             [:c "(decl [x: int = 1 y : int = 2])"]
             [:c "(decl [| static x : int = 1])"]
             [:c "(decl [x: static int = 1])"]
             [:c "(decl [x | static : int = 1])"]
             [:c "(decl [x: int = 1 | static])"]
             [:java "(defclass X (run | public : void []))"]
             [:swift "(defclass X [count | private var : Int])"]
             [:java "(defclass X (:public run: void []))"]
             [:swift "(defclass X [:var count: int])"]
             [:js "(decl [x: int | const = 1])"]
             [:swift "(decl [x = 1])"]
             [:swift "(decl [x | let = 1, y = 2])"]
             [:kt "(decl [x = 1])"]
             [:kt "(decl [x | val = 1, y = 2])"]
             [:kt "(decl [x | val var = 1])"]
             [:lua "(decl [x = 1])"]
             [:lua "(decl [x | const = 1])"]
             [:lua "(decl [x | local = 1, y = 2])"]
             [:lua "(decl [x: int | local = 1])"]
             [:swift "(decl [x: int | var 1])"]
             [:swift "(decl [x | let = 1 | var y = 2])"]
             [:swift "(decl [x: int | final = 1])"]
             [:swift "(decl [x y: int = 1])"]
             [:swift "(decl [x: int,, y: int])"]
             [:swift "(decl [x: int,])"]
             [:swift "(decl [x: int, y])"]
             [:swift "(let (decl [x | let = 1]) (visit x))"]
             [:swift "(doseq [v vs :let [x = v]] (visit x))"]
             [:cs "(for [v vs :let [x = v]] x)"]
             [:java "(defclass A (f: void [] (decl [x: int | let = 1])))"]
             [:cs "(defclass A (F: void [] (decl [x: int | readonly = 1])))"]
             [:js "(let [:const x = 1] (visit x))"]
             [:js "(doseq [v vs :let [:const x = v]] (visit x))"]
             [:js "(decl [x | const = 1, y = 2])"]
             [:lua "(decl [x | const = 1 y = 2])"]
             [:py "(decl [x: int 1])"]
             [:py "(decl [x = ])"]
             [:py "(defn f [x: int y: int] x)"]
             [:py "(fn [x: int] x)"]
             [:py "(let (decl [x = 1]) (print x))"]
             [:py "(doseq [v vs :let [x = v]] (print x))"]
             [:py "(for [v vs :decl [x = v]] x)"]
             [:py "(for [v vs :let [x = v]] x)"]]]
      (assert (fails? #(emit kind source)) [kind source]))
    (doseq [kind [:c :cpp :m :mm :h :glsl :metal :swift :py :js :lua]]
      (assert (fails? #(emit kind "(decl [x: int 1])")) kind)
      (assert (fails? #(emit kind "(decl [x 1])")) kind))
    (assert (= "int count;\nextern int other;\nint count_items(void);\n"
               (emit :c "(decl [count: int]) (decl [other: int | extern]) (decl count-items: int [])")))
    (assert (= "int values[2] = {1, 2};\n"
               (emit :c "(decl [values: [int 2] = [1 2]])")))
    (assert (= "extern int total;\nint total = 1;\n"
               (emit :c "(decl [total: int | extern]) (decl [total: int = 1])")))
    (doseq [bad ["(declare f: int [])" "(decl [a: int,])" "(decl f: int [] 1)" "[x: int = 1]"]]
      (assert (fails? #(emit :c bad)) bad))
    (assert (= "[x, 1]\n" (emit :swift "[x 1]")))
    (assert (= "let x;\n" (emit :js "(decl [x | let])")))
    (assert (= "[(a == b)]\n" (emit :swift "[(clo/infix \"==\" a b)]")))
    (assert (= "if flag {\n  let x = 1\n} else {\n  let x = 2\n}\n"
               (emit :swift "(if flag (decl [x | let = 1]) (decl [x | let = 2]))")))
    (assert (str/includes?
              (emit :swift "(defclass X [] (swift/prop x: Int = 1 (didSet (decl [n | let = x]) (print n))))")
              "didSet {\n      let n = x"))
    (doseq [[kind template] [[:c "(defn f: void [] %s)"] [:swift "(defn f [] %s)"]
                             [:java "(defclass A (f: void [] %s))"] [:cs "(defclass A (F: void [] %s))"]
                             [:js "(defn f [] %s)"] [:lua "(defn f [] %s)"]]
            old ["(def x = 1)" "(var x 1)" "(const x 1)" "(let x 1)" "(local x 1)"]]
      (assert (fails? #(emit kind (format template old))) [kind old]))
    (let [java #(example-output (compiler/dialect :java) {:context %1 :text %2})]
      (assert (= "() -> {\n  int x = 1;\n}" (java "expression" "(fn [] (decl [x: int = 1]))")))
      (doseq [decl ["(decl [x: int])" "(decl [x: int = 1])" "(decl [x: int | final])"]]
        (assert (str/starts-with? (java "statement" (str "(try " decl " (finally (close)))"))
                                  "try {\n") decl)))
    (assert (= "@MainActor private var x = 1\n" (emit :swift "(decl [x | @MainActor private var = 1])")))
    (assert (= "const int x;\n" (emit :c "(decl [x: int | const])")))
    (assert (= "API int x = 1;\nAPI y = 1;\nAPI int z = 1;\n"
               (emit :c "(decl [x | API = 1, y: API = 1, z: int | API = 1])")))
    (assert (str/includes?
              (emit :cs "(defclass View | public (render: void | public override [x: int] (draw x)))")
              "public override void render(int x)"))
    (assert (str/includes?
              (emit :swift "(defclass Counter [x: Int | private var]
                              (init | public [n: Int] (set! self.x n)))")
              "public init(n: Int)"))
    (assert (str/includes?
              (emit :java "(defclass Counter (Counter | public [n: int | final] (print n)))")
              "public Counter(final int n)"))
    (assert (= "bool flag = (a == b);\n" (emit :c "(decl [flag: bool = (clo/infix \"==\" a b)])")))
    (assert (= "static int width;\nstatic int height;\nint n = 0;\n"
               (emit :c "(decl [width height: int | static, n = 0])")))
    (let [source "(decl [x | #?(:js const :lua local) = 1])"]
      (assert (= "const x = 1;\n" (emit :js source)))
      (assert (= "local x = 1\n" (emit :lua source))))
    (assert (= "int x;\nint y;\nint z = 3;\n" (emit :c "(decl [x y: int, z = 3])")))
    (assert (= "private let x = 1\nvar y = 2\n" (emit :swift "(decl [x | private let = 1, y | var = 2])")))
    (assert (= "x, y = pair\nz = None\n" (emit :py "(decl [[x y] = pair, z = None])")))
    (assert (= "const [a, b] = pair;\nlet c = a;\n" (emit :js "(decl [[a b] | const = pair, c | let = a])")))
    (assert (= "def f():\n  x = 1\n" (emit :py "(defn f [] (decl [x = 1]))")))
    (assert (= "def f():\n  return [1, 2]\n" (emit :py "(defn f [] [1, 2])")))
    (let [source "#?(:py (decl [x: <dict str <list int>> = {}, y = x]) :swift (decl [x | var = 1, y | let = x]))"]
      (assert (= "x: dict[str, list[int]] = {}\ny = x\n" (emit :py source)))
      (assert (= "var x = 1\nlet y = x\n" (emit :swift source))))
    (doseq [kind [:c :cpp :m :mm :h :glsl :metal]]
      (let [code (emit kind "(defn sum: int [] (decl [x: int = 2, y: int = 3]) (clo/infix \"+\" x y))")]
        (assert (str/includes? code "int x = 2;\n  int y = 3;\n  return (x + y);") kind))))
  (let [source "#clo {:langs [:swift :java]
                         :subs {int [Int int]
                                void [Void void]
                                let [let final]
                                var [var,   ]}}
                (defclass Demo [x: int | let = 1]
                  (f: void []
                    (decl [a: int | var = 1, b: int | let = a])
                    (visit b)))"
        [swift java] (map :code (compiler/compile-module (compiler/read-module source) "Demo.clo" {}))]
    (assert (str/includes? swift "let x: Int = 1"))
    (assert (str/includes? swift "var a: Int = 1\n    let b: Int = a"))
    (assert (str/includes? java "final int x = 1;"))
    (assert (str/includes? java "int a = 1;\n    final int b = a;"))))

(defn member-access-tests []
  (doseq [[kind dialect] compiler/dialects :when (get-in dialect [:expressions 'get])]
    (let [read-expr #(example-output dialect {:context "expression" :text %})
          write-stmt #(example-output dialect {:context "statement" :text %})]
      (assert (= "x.link.open" (read-expr "x.link.open") (read-expr "(get x .link.open)")
                 (read-expr "(get-in x [.link .open])")) kind)
      (assert (= "lookup(k).link.open" (read-expr "(get (lookup k) .link.open)")
                 (read-expr "(get-in (lookup k) [.link.open])")) kind)
      (assert (= (read-expr "(get-in rows [i .link .open])")
                 (read-expr "(get-in rows [i .link.open])")) kind)
      (when (get-in dialect [:statements 'set-in!])
        (assert (= (write-stmt "(set! (lookup k) .link.open v)")
                   (write-stmt "(set-in! (lookup k) [.link.open] v)")
                   (write-stmt "(set-in! (lookup k) [.link .open] v)")) kind))
      (when (= kind :cs)
        (assert (= "lookup(k).link.open = v;" (write-stmt "(set! (get (lookup k) .link.open) v)"))))
      (doseq [step [".link..open" ".link." ".link->open"]
              :when (or (not (:pointer-members? dialect)) (not (str/includes? step "->")))]
        (let [error (try (read-expr (str "(get x\n  " step ")")) nil
                         (catch clojure.lang.ExceptionInfo e e))]
          (assert (= [2 3] ((juxt :row :col) (meta (:form (ex-data error))))) [kind step])))))
  (let [emit (fn [d body] (compiler/compile-source d (str "(defn f: int [] " body ")")))
        swift (compiler/load-language "swift")]
    (doseq [kind [:c :cpp :m :mm :h]]
      (assert (str/includes? (emit (compiler/dialect kind) "(get p ->width)") "p->width"))
      (assert (str/includes? (emit (compiler/dialect kind) "(get p ->link.open)") "p->link.open")))
    (doseq [d [swift (compiler/dialect :glsl) (compiler/dialect :metal)]]
      (assert (str/includes? (emit d "(clo/-> (get-in p [.values 0]) scale)") "scale(p.values[0])"))
      (doseq [body ["p->width" "(get p ->width)" "(get-in p [.view ->width])"
                    "(set! p ->width 2) 1" "(set-in! p [0 ->width] 2) 1"]]
        (let [error (try (emit d body) nil (catch clojure.lang.ExceptionInfo e e))]
          (assert (= (str "Pointer member access is unavailable in " (:id d)) (ex-message error)) body)
          (assert (:col (meta (:form (ex-data error)))) body))))))

;;——————————————————————————————————————————————————————————————————————————————
;; Language boundaries
;;——————————————————————————————————————————————————————————————————————————————

(defn type-boundary-tests []
  (let [emit (fn [kind source] (compiler/emit kind (read-forms source kind) {}))
        cpp ["(defn borrow: View& [v: View&] v)"
             "(defn borrow: (& View) [v: View&] v)"
             "(defn borrow: (> View const &) [v: View&] v)"
             "(defn f: void [v: View&] (return))"
             "(defn f: void [v: (& View)] (return))"
             "(defn f: void [v: (> View const &)] (return))"
             "(defn f: void [v: (Box int)] (return))"
             "(defn f: void [v: (std::vector int)] (return))"]
        scoped ["(defn f: void [v: gfx::Point] (return))"]
        objc ["(defn f: void [v: (id Texture)] (return))"
              "(defn f: void [v: (objc/weak id)] (return))"
              "(defn f: void [v: (> Texture objc/strong *)] (return))"]]
    (doseq [kind [:c :cpp :m :mm :h :metal :glsl]
            [supported forms] [[#{:cpp :mm :h} cpp] [#{:m :mm :h} objc]
                               [#{:cpp :mm :h :metal} scoped]]
            source forms]
      (if (supported kind)
        (assert (seq (emit kind source)) [kind source])
        (assert (fails? #(emit kind source)) [kind source])))
    (doseq [kind [:mm :h]]
      (assert (str/includes? (emit kind "(defn make: View* [] (cpp/new View #[window :contentView]))")
                             "return new View([window contentView]);"))
      (assert (= "using Items = std::vector<id<Texture>>;\n"
                 (emit kind "(using Items: (std::vector (id Texture)))"))))
    (doseq [kind [:c :m]]
      (assert (fails? #(emit kind "(defn f: int [] (std::max 1 2))"))))))

(defn substitution-tests []
  (let [header "#clo
                {:langs [       :js   :lua :py]
                 :subs  {nil   [null  nil  None]
                         true  [true  true True]
                         false [false false False]}}"
        body "(use nil true false)"
        forms (:forms (compiler/read-module (str header "\n" body)))]
    (doseq [[id expected] [[:js "use(null, true, false);\n"]
                           [:lua "use(nil, true, false)\n"]
                           [:py "use(None, True, False)\n"]]
            :let [dialect (compiler/dialect id)]]
      (assert (= expected (compiler/compile-forms dialect (forms id))) id)
      (assert (= [6 6] ((juxt :row :col) (meta (second (first (forms id)))))) id)
      (assert (= (str "use(nil, true, false)" (:end dialect) "\n")
                 (compiler/compile-source dialect body)) id)))
  ;; A value row never supplies a predicate. Without call rows these are ordinary names.
  (doseq [[id dialect] compiler/dialects, head '[nil? some?]]
    (assert (not (get-in dialect [:expressions head])) [id head]))
  (let [source "#clo {:langs [:js] :subs {nil [null]}}
                (use (nil? nil) (some? false))"
        forms (get-in (compiler/read-module source) [:forms :js])]
    (assert (= "use(nil_QMARK_(null), some_QMARK_(false));\n"
               (compiler/compile-forms (compiler/dialect :js) forms))))
  (let [source "#clo
                {:langs [           :js         :py]
                 :subs  {(= a b)   [(clo/infix \"===\" a b) (clo/infix \"==\" a b)]
                         nil       [null        None]
                         (nil? x)  [(clo/infix \"==\" x null) (is x None)]
                         (some? x) [(clo/infix \"!=\" x null) (is-not x None)]}}
                (use (= x nil) (nil? x) (some? (next-value)))"
        forms (:forms (compiler/read-module source))]
    (assert (= "use((x === null), (x == null), (next_value() != null));\n"
               (compiler/compile-forms (compiler/dialect :js) (:js forms))))
    (assert (= "use((x == None), (x is None), (next_value() is not None))\n"
               (compiler/compile-forms (compiler/dialect :py) (:py forms)))))
  ;; A call pattern leaves the same name alone in bindings and value positions.
  (let [header "#clo
                {:langs [                        :js                     :lua]
                 :subs  {(count xs)             [(get xs .length)        (lua/len xs)]
                         (str/includes? s part) [(call s .includes part) (clo/infix \"~=\" (string.find s part 1 true) nil)]}}"
        body "(defn f [count, xs, s] (use count (count xs) (str/includes? s \".\")))"
        forms (:forms (compiler/read-module (str header "\n" body)))]
    (assert (= '(defn f [count xs s] (use count (get xs .length) (call s .includes ".")))
               (first (:js forms))))
    (assert (str/includes? (compiler/compile-forms (compiler/dialect :lua) (:lua forms))
                           "use(count, (#xs), (string.find(s, \".\", 1, true) ~= nil))"))
    (assert (fails? #(compiler/read-module (str header " (count xs ys)")))))
  (let [header "#clo
                {:langs [             :js                 :lua]
                 :subs  {(add ...)   [(clo/infix \"+\" ...)             (clo/infix \"+\" ...)]
                         (max ...)   [(Math.max ...)      (math.max ...)]
                         (log k ...) [(write k (fmt ...)) (print k ...)]}}"
        read-body #(:forms (compiler/read-module (str header "\n" %)))
        body "(use max #?(:js (max)) (max x) (max (next) (add a b c) #?(:js d :lua e)))"
        forms (read-body body)]
    (assert (= "use(max, Math.max(), Math.max(x), Math.max(next(), (a + b + c), d));\n"
               (compiler/compile-forms (compiler/dialect :js) (:js forms))))
    (assert (= '[(use max (math.max x) (math.max (next) (clo/infix "+" a b c) e))]
               (:lua forms)))
    (let [logs (read-body "(log key) (log key k (add x y))")]
      (assert (= '[(write key (fmt)) (write key (fmt k (clo/infix "+" x y)))] (:js logs)))
      (assert (= '[(print key) (print key k (clo/infix "+" x y))] (:lua logs))))
    (assert (fails? #(read-body "(log)")))
    (assert (fails? #(compiler/compile-forms (compiler/dialect :js) (:js (read-body "(add x)"))))))
  (let [source "#clo
                {:langs [                        :m                        :mm]
                 :subs  {(str/includes? s part) [#[s :containsString part] #[s :containsString part]]}}
                (str/includes? name needle)"
        forms (:forms (compiler/read-module source))]
    (doseq [id [:m :mm]]
      (assert (= '[(objc/send name :containsString needle)] (forms id)))))
  (let [source "#clo {:langs [:js] :subs {size [count] (count xs) [(get xs .length)]}}
                (use (size xs) (count xs))"]
    (assert (= '[(use (count xs) (get xs .length))]
               (get-in (compiler/read-module source) [:forms :js]))))
  ;; The source keys are symbols. Replacements are final, even if another row
  ;; maps the same spelling. A blank column still omits its argument.
  (let [source "#clo {:langs [:js :lua]
                         :subs {nil [missing nil] missing [other,] false [nil false]}}
                (use nil missing false \"nil\")"
        forms (:forms (compiler/read-module source))]
    (assert (= "use(missing, other, nil, \"nil\");\n"
               (compiler/compile-forms (compiler/dialect :js) (:js forms))))
    (assert (= "use(nil, false, \"nil\")\n"
               (compiler/compile-forms (compiler/dialect :lua) (:lua forms)))))
  (doseq [header ["(ns Flags.swift {:outputs [:swift] :swift {:auto-arg-labels? false}})"
                  "#clo {:langs [:swift] :opts {:swift {:auto-arg-labels? false}}}"]]
    (let [module (compiler/read-module (str header "\n(defn f: Bool [x: Bool] false)"))]
      (assert (false? (get-in module [:swift :auto-arg-labels?])))
      (assert (= (symbol "false") (last (first (get-in module [:forms :swift])))))))
  (let [header "#clo
                {:langs [             :swift  :java]
                 :subs  {bool        [Bool    boolean]
                         var         [var,    ]
                         (str/= a b) [(clo/infix \"==\" a b) (call a .equals b)]}
                 :opts  {:swift {:auto-arg-labels? false}}}"
        body "(defclass Sample [active: bool | var = false]
                (same: bool [x y: String] (return (str/= x y))))"
        module (compiler/read-module (str header "\n" body))
        outputs (compiler/compile-module module "Sample.clo" {:standalone true})
        [swift java] (map :code outputs)]
    (assert (= ["Sample.swift" "Sample.java"] (map :filename outputs)))
    (assert (= 7 (:row (meta (first (get-in module [:forms :swift]))))))
    (assert (str/includes? swift "var active: Bool = false"))
    (assert (str/includes? swift "func same(_ x: String, _ y: String) -> Bool"))
    (assert (str/includes? swift "return (x == y)"))
    (assert (str/includes? java "boolean active = false;"))
    (assert (str/includes? java "return x.equals(y);"))
    (assert (fails? #(compiler/read-module (str header " (str/= x)")))))
  (let [source "#clo
                {:langs [      :glsl :metal]
                 :subs  {vec2 [vec2  float2]}}
                (defn unit: vec2 [] (vec2 1.0))"
        [glsl metal] (compiler/compile-module (compiler/read-module source) "unit.clo" {})]
    (assert (str/includes? (:code glsl) "vec2 unit("))
    (assert (str/includes? (:code metal) "float2 unit("))
    (assert (str/includes? (:code glsl) "return vec2(1.0)"))
    (assert (str/includes? (:code metal) "return float2(1.0)")))
  (let [source "#clo
                {:langs [             :swift, :java]
                 :subs  {int         [Int     int]
                         void        [Void    void]
                         m/public    [,       public]
                         m/mutable   [var,         ]
                         (m/trace)   [,       (trace)]
                         nothing     [nil,    null]
                         (m/absent)  [nil,    null]}}
                (defclass Sample [n: int | m/public m/mutable = 0,
                                  next: int | m/mutable = 1,
                                  end: int | #?(:swift let) = 2]
                  (run: void [] (m/trace) (use nothing (m/absent))))"
        [swift java] (map :code (compiler/compile-module (compiler/read-module source) "Sample.clo" {}))]
    (assert (str/includes? swift "var n: Int = 0"))
    (assert (str/includes? swift "var next: Int = 1"))
    (assert (str/includes? swift "let end: Int = 2"))
    (assert (str/includes? java "int next = 1;"))
    (assert (str/includes? java "int end = 2;"))
    (assert (not (str/includes? swift "trace")))
    (assert (str/includes? swift "use(nil, nil)"))
    (assert (str/includes? java "public int n = 0;"))
    (assert (str/includes? java "trace();"))
    (assert (str/includes? java "use(null, null);")))
  (let [module (compiler/read-module
                 "#clo {:langs [:java :swift :js]
                           :subs {m/x [a,,b] m/y [a, ; skip the middle
                                                  ,b] (m/g x y) [(f x, y) (f x y) (f x y)]}}
                  (use m/x m/y (m/g a b))")]
    (assert (= '((use a a (f a b))) (get-in module [:forms :java])))
    (assert (= '((use (f a b))) (get-in module [:forms :swift])))
    (assert (= '((use b b (f a b))) (get-in module [:forms :js]))))
  (let [source "#clo
                {:langs [:swift :java]
                 :subs {strings [[String] <List String>]
                        groups [[[String]] <List <List String>>]
                        (list/empty) [[] (new <ArrayList>)]
                        (list/new) [(<Array String>) (new <ArrayList>)]
                        (time/start) [1700000000000 1700000000000L]}}
                (defclass Sample [xs: strings | #?(:swift let) = (list/empty),
                                  ys: strings | #?(:swift let) = (list/new),
                                  zs: groups | #?(:swift let) = (list/empty),
                                  t: #?(:swift Int :java long) | #?(:swift let) = (time/start)])"
        [swift java] (map :code (compiler/compile-module (compiler/read-module source) "Sample.clo" {}))]
    (doseq [fragment ["let xs: [String] = []" "let ys: [String] = Array<String>()"
                      "let zs: [[String]] = []" "let t: Int = 1700000000000"]]
      (assert (str/includes? swift fragment) swift))
    (doseq [fragment ["List<String> xs = new ArrayList<>();" "List<String> ys = new ArrayList<>();"
                      "List<List<String>> zs = new ArrayList<>();" "long t = 1700000000000L;"]]
      (assert (str/includes? java fragment) java)))
  (let [module (compiler/read-module
                 "#clo {:subs {; } ignored
                                  (data/items) [[a, b], (items a b)]
                                  (data/text) [\"{a,b}\" \"}\"]}
                           :langs [:swift :java]}
                  (use (data/items) (data/text))")]
    (assert (= '((use [a b] "{a,b}")) (get-in module [:forms :swift])))
    (assert (= '((use (items a b) "}")) (get-in module [:forms :java]))))
  (doseq [[row key token reason] [["names [[String]]" "names" "]" "Missing substitution for :java"]
                                  ["names [A B C]" "names" "C" "Too many"]
                                  ["(m/f x) [(f x) (g x x)]" "(m/f x)" "(g" ":java"]
                                  ["(m/n) [1L 1L]" "(m/n)" "1L" ":swift"]
                                  ["a [b c] a [x y]" "a" "a [x" "Duplicate"]]]
    (let [line (str "   " row "}}")
          source (str "#clo\n{:langs [:swift :java]\n :subs {\n" line "\n(defclass X [])")
          error (try (compiler/read-module source) nil (catch clojure.lang.ExceptionInfo e e))
          col (inc (if (= token "]") (str/last-index-of line token) (str/index-of line token)))]
      (assert error row)
      (let [message (output/diagnostic "Sample.clo" source error)]
        (assert (and (str/starts-with? message (str "Sample.clo:4:" col ": Substitution " key))
                     (str/includes? message reason)
                     (str/includes? message line)) message))))
  (doseq [bad ["{:langs [:java :java]}" "{:langs [:swift] :opts {:java {}}}"
               "{:langs [:swift] :subs [[m/t Bool]]}"
               "{:langs [:swift] :subs {m/t Bool}}"
               "{:langs [:swift :java] :subs {m/t [Bool]}}"
               "{:langs [:swift] :subs {m/t [Bool boolean]}}"
               "{:langs [:swift] :subs {m/t [Bool,]}}"
               "{:langs [:swift :java] :subs {(m/f x) [, (f x)]}}"
               "{:langs [:swift] :subs {(m/f x) [nil]}}"
               "{:langs [:swift] :subs {:m/k [word]}}"
               "{:langs [:swift :java] :subs {:m/const [nil :final]}}"
               "{:langs [:swift :java] :subs {:m/var [:var, nil]}}"
               "{:langs [:swift] :subs {:bare [:var]}}"
               "{:langs [:swift] :subs {(:bare x) [(f x)]}}"
               "{:langs [:swift] :subs {count [n] (count xs) [(size xs)]}}"
               "{:langs [:js] :subs {(f ... x) [(g ... x)]}}"
               "{:langs [:js] :subs {(f x) [(g x ...)]}}"
               "{:langs [:js] :subs {(f ...) [(g)]}}"
               "{:langs [:js] :subs {(f ...) [(g ... ...)]}}"
               "{:langs [:js] :subs {(f ...) [(...)]}}"
               "{:langs [:js] :subs {(f ...) [(g [...])]}}"
               "{:langs [:js] :subs {(f x ...) [(g ... x)]}}"
               "{:langs [:js :lua] :subs {(f ...) [(g ...), ]}}"
               "{:langs [:swift] :subs {(m/f x) [(+ x x)]}}"
               "{:langs [:swift] :subs {(m/f x y) [(+ y x)]}}"
               "{:langs [:swift] :subs {m/f [g] (m/f x) [(g x)]}}"]]
    (assert (fails? #(compiler/read-module (str "#clo " bad " (defclass X [])"))) bad)))

(defn dialect-tests []
  (let [failure (fn [f] (try (f) nil (catch clojure.lang.ExceptionInfo e e)))
        compile-one (fn [kind body]
                      (let [source (str "(ns example {:outputs [" kind "]}) (defn f: void [] " body ")")]
                        (:code (first (compiler/compile-module (compiler/read-module source) "example.clo" {})))))]
    (assert (= #{:c :cpp :m :mm :h :metal :glsl :cs :java :kt :swift :py :lua :js :css :html :plist :mobileconfig} (set (keys compiler/dialects))))
    ;; A new output gets its extension and directive syntax from the same language map.
    (let [extra (-> (compiler/dialect :c)
                    (assoc :id :extra)
                    (assoc-in [:module 'pp/use] (fn [path] (str "use " path "\n"))))]
      (with-redefs [compiler/dialects (assoc compiler/dialects :extra extra)]
        (let [module (compiler/read-module "(ns demo.extra {:outputs [:extra]}) ##(use \"math\")")]
          (assert (= [{:kind :extra :filename "demo.extra" :code "use math\n"}]
                     (compiler/compile-module module "demo.extra.clo" {:standalone true}))))
        (assert (failure #(compiler/read-module "(ns demo {:outputs [:c]}) ##(use \"math\")")))))
    (assert (failure #(compiler/emit :metal (read-forms "(using-namespace metal)" :metal) {})))
    (doseq [kind [:c :m]]
      (assert (failure #(compiler/emit kind (read-forms "(using Count: int)" kind) {}))))
    (let [forms (read-forms "(defn twice: int [x: int] (clo/infix \"+\" x x))
                             (defn twice: float [x: float] (clo/infix \"+\" x x))")]
      (assert (str/includes? (compiler/emit :metal forms {}) "float twice(float x)"))
      (doseq [kind [:c :cpp :glsl]]
        (assert (= "Duplicate function in twice" (ex-message (failure #(compiler/emit kind forms {})))))))
    (doseq [kind [:m :mm :h]]
      (assert (str/includes? (compile-one kind "#[obj :draw]") "[obj draw];")))
    (doseq [kind [:cpp :mm :h]]
      (assert (str/includes? (compile-one kind "(run (fn: int [] 1))") "[=]() -> int"))
      (doseq [captures ["[]" "[&]" "[=, &x]" "[&, x]" "[&alias = x]"]]
        (assert (str/includes? (compile-one kind (str "(run (fnc: int " captures " [] 1))"))
                               (str captures "() -> int")))))
    (doseq [captures ["x" "[x y]" "[x,]" "[x: int]" "[x, &x]" "[x, =]" "[&, =]"
                      "[=, x]" "[&, &x]" "[x | weak]" "[x =]" "[&this]"]]
      (assert (failure #(compile-one :cpp (str "(run (fnc: int " captures " [] 1))")))))
    (doseq [kind [:mm :h]]
      (assert (str/includes? (compile-one kind "(run (objc/block : int [] 1))") "^int()")))
    (assert (str/includes? (compile-one :m "(run (fn: int [] 1))") "^int()"))
    (let [call "(run #?(:m (fn: int [] 1) :mm (objc/block : int [] 1) :cpp (fn: int [] 1)))"]
      (doseq [[kind spelling] [[:m "^int()"] [:mm "^int()"] [:cpp "[=]() -> int"]]]
        (assert (str/includes? (compile-one kind call) spelling))))
    (doseq [kind [:m :mm :cpp :h]]
      (doseq [bad ["(run (fn: int :block [] 1))" "(run (fn: int :block [] 1))"
                   "(run (cpp/lambda : int [] 1))"]]
        (assert (failure #(compile-one kind bad)) [kind bad])))
    (doseq [kind [:m :cpp]]
      (assert (failure #(compile-one kind "(run (objc/block : int [] 1))"))))
    (doseq [kind [:c :cpp :glsl :metal]]
      (assert (failure #(compile-one kind "#[obj :draw]"))))
    ;; Unqualified extensions only affect the language that implements them.
    (assert (str/includes? (compile-one :glsl "(discard)") "discard;"))
    (doseq [kind [:c :h :m :mm :cpp :metal]]
      (assert (str/includes? (compile-one kind "(discard)") "discard();"))
      (let [error (failure #(compile-one kind "(glsl/precision highp float)"))]
        (assert (= '(glsl/precision highp float) (:form (ex-data error))))
        (assert (= kind (:dialect (ex-data error))))))
    (assert (str/includes? (compiler/compile-source (compiler/dialect :c)
                            "(defn using-namespace: int [] 1)
                             (defn f: int [] (using-namespace))")
                           "return using_namespace();"))
    (doseq [kind [:c :cpp :m :mm :h :glsl :metal]]
      (let [emit #(compiler/compile-source (compiler/dialect kind) %)
            body "(defn f: void [] (decl [local: int]))"]
        (assert (str/includes? (emit (str "(decl [shared: int]) " body)) "int shared;"))
        (assert (fails? #(emit (str "(var shared: int) " body))))
        (assert (fails? #(compile-one kind "[local: int]")))))
    (doseq [kind [:c :m :metal :glsl], op '[yield await]]
      (let [error (failure #(compile-one kind (str "(" op " x)")))]
        (assert (= op (first (:form (ex-data error)))) [kind op])))
    (doseq [kind [:cpp :mm :h]]
      (let [emit #(compiler/compile-source (compiler/dialect kind) %)]
        (assert (str/includes? (emit "(defn f: Stream [] (await (ready)) (yield 1))")
                               "co_await ready();\n  co_yield 1;"))
        (assert (str/includes? (emit "(defn f: Task [] (await (load)))") "co_return (co_await load());"))
        (assert (str/includes? (emit "(defn f: Stream [] (yield 1) (return))") "co_return;"))
        (assert (str/includes? (emit "(defn f: int [] (run (fn: Stream [] (yield 1))) 2)")
                               "return 2;"))))
    (assert (every? compiler/reserved common/core-forms))
    (assert (compiler/reserved '**))
    (assert (not (compiler/reserved 'xor)))
    (let [swift (compiler/load-language "swift")
          custom (update swift :statements dissoc 'when)
          source "(defn f: void [] (when ready (draw)))"
          error (failure #(compiler/compile-source custom source))]
      (assert (= "(await load())\n" (compiler/compile-source swift "(await (load))")))
      (assert (= "yield is unavailable in swift"
                 (ex-message (failure #(compiler/compile-source swift "(yield x)")))))
      (assert (= "when is unavailable in swift" (ex-message error)))
      (assert (= '(when ready (draw)) (:form (ex-data error))))
      (assert (str/includes? (compiler/compile-source custom "(defn f: void [] (draw))") "draw()")))
    (doseq [[kind body] [[:glsl "(discard 1)"] [:glsl "(decl [x: int = (discard)])"]
                         [:c "(dotimes i (return))"] [:c "(when true)"]
                         [:c "(when true (break))"] [:c "(:simple)"]]]
      (assert (failure #(compile-one kind body))))
    ;; A test-only dialect change must affect C++ without changing the C backend.
    (let [body "(decl [n | const = 2]) (decl [x = 0]) (dotimes [i n] (when (clo/infix \"==\" i 1) (set! x i)))"
          expected (compile-one :c body)]
      (assert (= expected (compile-one :cpp body)))
      (with-redefs [compiler/dialects (update-in compiler/dialects [:cpp :statements] dissoc 'when)]
        (assert (= expected (compile-one :c body)))
        (assert (= 'when (first (:form (ex-data (failure #(compile-one :cpp body)))))))))))

;;——————————————————————————————————————————————————————————————————————————————
;; Conversions and assignments
;;——————————————————————————————————————————————————————————————————————————————

(defn native-operator-tests []
  (let [emit #(example-output (compiler/dialect %1) {:context "expression" :text %2})]
    (doseq [kind [:c :cpp :h :m :mm :swift :glsl :metal :java :cs :js :py]]
      (assert (= "(5 ^ 3)" (emit kind "(^ 5 3)")) kind))
    (assert (= "(5 xor 3)" (emit :kt "(xor 5 3)")))
    (assert (= "(5 ^ 3)" (emit :lua "(^ 5 3)")))
    (assert (fails? #(emit :kt "(^ 5 3)")))
    (doseq [kind [:c :cpp :h :m :mm :swift :glsl :metal :java :js :py]]
      (assert (= "(7 & (12 >> 1))"
                 (emit kind "(& 7 (>> 12 1))")) kind))
    (assert (= "(7 and (12 shr 1))" (emit :kt "(and 7 (shr 12 1))")))
    (assert (= "(7 & (1 << 2))" (emit :cs "(& 7 (<< 1 2))")))
    (assert (= "(x >> 1)" (emit :cs "(>> x 1)")))
    (assert (= "(x << 1)" (emit :py "(<< x 1)")))
    (assert (= "(x >>> 1)" (emit :java "(>>> x 1)")))
    (doseq [kind [:c :cpp :h :m :mm :java :cs :py :js :swift :glsl :metal]]
      (assert (= "(~x)" (emit kind "(~ x)")) kind))
    (doseq [kind [:kt :lua]]
      (assert (fails? #(emit kind "(~ x)")) kind))
    (doseq [source ["(& x y)" "(| x y)" "(<< x y)" "(>> x y)"]]
      (assert (fails? #(emit :kt source)) source)))
  (let [module (compiler/read-module
                 "#clo {:langs [:java :kt]
                        :subs {number [int Int]
                               (bits/and a b) [(& a b) (and a b)]
                               (bits/xor a b) [(^ a b) (xor a b)]}}
                  (defclass Mask [n: number | private =
                    #?(:java (bits/and (left) (right))
                       :kt (clo/-> (left) (bits/and (right)))),
                    x: number | private = (bits/xor (left) (right))])")
        [java kt] (map :code (compiler/compile-module module "Mask.clo" {}))]
    (assert (str/includes? java "private int n = (left() & right());"))
    (assert (str/includes? kt "private val n: Int = (left() and right())"))
    (assert (str/includes? java "private int x = (left() ^ right());"))
    (assert (str/includes? kt "private val x: Int = (left() xor right())"))))

(defn infix-form-tests []
  (let [emit #(example-output (compiler/dialect %1) {:context "expression" :text %2})]
    (doseq [kind [:c :cpp :h :m :mm :swift :glsl :metal :java :kt :cs :js :py :lua]]
      (when-not (#{:kt :py :lua} kind)
        (doseq [head '[and or]]
          (assert (not (get-in (compiler/dialect kind) [:expressions head])) [kind head])))
      (assert (= (if (= :cs kind) "((left() + right()) + last())" "(left() + right() + last())")
                 (emit kind "(clo/infix \"+\" (left) (right) (last))")) kind))
    (assert (= "(a && b)" (emit :js "(clo/infix \"&&\" a b)")))
    (assert (= "(a and b)" (emit :kt "(clo/infix \"and\" a b)")))
    (assert (= "(x is not None)" (emit :py "(clo/infix \"is not\" x None)")))
    (assert (= "(a .. b)" (emit :lua "(clo/infix \"..\" a b)")))
    (assert (= "((a = b) * c)" (emit :cs "(clo/infix \"*\" (set! a b) c)")))
    (doseq [[kind op] [[:js "**"] [:py "**"] [:lua "^"]]]
      (assert (= (str "((-2) " op " 2)")
                 (emit kind (str "(clo/infix \"" op "\" -2 2)"))) kind))
    (doseq [bad ["(clo/infix op a b)" "(clo/infix \"\" a b)"
                 "(clo/infix \" + \" a b)" "(clo/infix \"+; run()\" a b)"
                 "(clo/infix \"+\")" "(clo/infix \"+\" a)"]]
      (assert (fails? #(emit :js bad)) bad))
    (doseq [kind [:css :html :plist]]
      (assert (fails? #(compiler/compile-source (compiler/dialect kind)
                        "(clo/infix \"+\" a b)")) kind))))

(defn native-attribute-tests []
  (doseq [[kind language] compiler/dialects]
    (assert (not (:metadata language)) kind)
    (assert (not (:metadata-target? language)) kind))
  (let [emit #(compiler/compile-source (compiler/dialect %1) %2)]
    (assert (= "__declspec(dllimport) int external(void);\n"
               (emit :h "(decl external: int | (__declspec dllimport) [])")))
    (assert (str/starts-with?
              (emit :h "(defn init: void | (__attribute__ constructor) static inline [] (return))")
              "__attribute__((constructor)) static inline void init(void)"))
    (doseq [[kind source]
            [[:c "(decl init: void | (__attribute__ constructor) [])"]
             [:c "(decl [n: int | (__attribute__ constructor)])"]
             [:c "(defn init: int | (__attribute__ constructor) [] 0)"]
             [:c "(defn init: void | (__attribute__ constructor) [n: int] (return))"]
             [:c "(defn init: void [n: int | (__attribute__ constructor)] (return))"]
             [:h "(defn init: void | (__attribute__ constructor) inline [] (return))"]
             [:h "(defn init: void | (__attribute__ constructor) static [] (return))"]
             [:h "(decl [n: int | (__declspec dllimport)])"]
             [:c "(defn external: int | (__declspec dllimport) [] 0)"]
             [:c "(defn init: void [n: int | (__declspec dllimport)] (return))"]
             [:swift "(defclass Counter [^:var n: Int = 0])"]
             [:metal "(defstruct V [^{:metal \"position\"} p: float4])"]]]
      (assert (fails? #(emit kind source)) [kind source])))
  (doseq [[kind source] [[:c "(defn init: void | (__attribute__ constructor) static [] (return))"]
                         [:h "(decl external: int | (__declspec dllimport) [])"]
                         [:h "(defn init: void | (__attribute__ constructor) static inline [] (return))"]]]
    (let [module (compiler/read-module (str "#clo {:langs [" kind "]}\n" source))]
      (assert (seq (compiler/compile-module module "attributes.clo" {})))
      (assert (seq (get-in module [:forms kind]))))))

(defn conversion-tests [dir]
  (let [emit #(example-output (compiler/dialect :c) {:context "expression" :text %})]
    (assert (= "(-x)" (emit "(clo/prefix \"-\" x)")))
    (assert (= "(a - b - c)" (emit "(clo/infix \"-\" a b c)")))
    (assert (= "(x ^ (y / z))" (emit "(^ x (clo/infix \"/\" y z))")))
    (doseq [bad ["(clo/infix \"-\")" "(clo/infix \"+\" x)" "(~ x y)" "(clo/infix \"/\" x)"]]
      (assert (fails? #(emit bad)) bad)))
  (doseq [id [:c :cpp :m :mm :h]
          t '[int unsigned double float]]
    (let [emit #(example-output (compiler/dialect id) {:context "expression" :text %})
          explicit (str "(cast x : " t ")")
          error (try (emit (str "(" t " x)")) nil
                     (catch clojure.lang.ExceptionInfo e e))]
      (assert (= (str "((" t ")x)") (emit explicit)))
      (assert (and error (str/includes? (ex-message error) explicit)) [id t])))
  (doseq [id [:glsl :metal]]
    (assert (= "float(x)" (example-output (compiler/dialect id) {:context "expression" :text "(float x)"}))))
  ;; A host may define these names itself. The compiler never chooses a vector helper.
  (let [forms (read-forms "(defn f: vec2 [p: vec2, x: double] (mix (clo/infix \"*\" p x) p x))")]
    (doseq [target [:c :glsl]]
      (assert (str/includes? (compiler/emit target forms {}) "mix((p * x), p, x)"))))
  (let [forms (read-forms "(defn f: double [x: double] (mix (sin x) 1.0 x))")]
    (assert (str/includes? (compiler/emit :c forms {:standalone true}) "mix(sin(x), 1.0, x)")))
  (let [forms (read-forms "(defn f: double [p: Rotation] p.x)")]
    (doseq [target [:c :glsl]]
      (assert (str/includes? (compiler/emit target forms {}) "return p.x;"))))
  ;; These forms all have a native spelling. Some require a diagnostic from the host.
  (doseq [body ["(defn f: void [] (run (fn: int [] 1.5)))"
                "(defn f: Pair [] (init [0] : Other))"
                "(defn f: void [] (call-in handlers [0.5 .update]))"
                "(defn write: void [p: (* float)] (set! *p 1f))
                (defn f: void [p: (* (const float))] (write p))"
                "(defn f: int [a: [int 3]] (get-in a [.x]))"
                "(defn f: int [a: [int 3]] (get-in a [0 1]))"
                "(defn f: int [a: [int 3]] (get a 0.5))"
                "(defn f: int [a: [int 2 2]] (decl [p: (* [int 3]) = a]) 0)"
                "(defn f: int [a: [(const int) 2 2]] (decl [p: (* [int 2]) = a]) 0)"
                "(defn f: int [] (decl [a: [int 2] = [1 2.0]]) (get a 0))"
                "(defn f: void [a: [float 3]] (set! a 0 1f))
                (defn g: void [x: [(const float) 3]] (f x))"
                "(defn f: int [a: [int 3]] (get a 0))
                (defn g: int [x: [int 2]] (f x))"
                "(defn f: int [] (~ (cast 1 : unsigned)))"
                "(defn f: void [] (log-value 1)) (defn g: int [] (f))"
                "(defn f: int [] (get-in table [0 1.0]))"
                "(defn f: void [n: size_t] (dotimes [i: int, n] (break)))"
                "(defn f: void [n: int] (dotimes [i: size_t, n] (break)))"
                "(defn f: int [n: int] (decl [x: int | static = n]) x)"
                "(defn f: int [] (decl [x: int | static = (next-value)]) x)"]]
    (assert (seq (compiler/emit :m (read-forms body) {})) body))
  (let [emit #(compiler/emit :c (read-forms %) {})
        code (emit "(decl [initial: unsigned | static = 0])
                    (defn next-count: unsigned [x: unsigned] (clo/infix \"+\" x 1))
                    (defn probe: double []
                      (decl [x: unsigned = 0])
                      (decl [a: [unsigned 2] = [0 1]])
                      (decl [step: float | const = 1])
                      (when initial (return 0))
                      (decl [i: unsigned = 0])
                      (while (clo/infix \"<\" i (next-count 1))
                        (set! i (clo/infix \"+\" i (get a 1))))
                      (clo/infix \"+\" x i step))")
        source (fs/file dir "conversions.c")
        exe (fs/file dir "conversions")]
    (doseq [line ["static unsigned initial = 0;" "unsigned x = 0;" "float step = 1;"
                  "unsigned i = 0;" "next_count(1)" "return 0;"]]
      (assert (str/includes? code line) code))
    (spit source (str code "int main(void) { return probe() != 3; }\n"))
    (doseq [lang ["c" "c++"]]
      (run {} "clang" "-x" lang "-Wall" "-Werror" source "-o" exe)
      (run {} exe))
    (doseq [bad ["(defn f: int [p: int*] (get p 0.5))"
                 "(defn f: int [p: int*] (get p 0)) (defn g: int [] (f 1.5))"
                 "(defn f: int* [] 1.5)"]]
      (spit source (emit bad))
      (let [{:keys [exit err]} (p/shell {:continue true :shutdown p/destroy :err :string}
                                        "clang" "-fsyntax-only" (str source))]
        (assert (and (pos? exit) (str/includes? err "error:")) err)))))

(defn assignment-tests [dir]
  ;; Host compilers decide which assignments are legal. Clo must emit them all.
  (doseq [body ["(defn f: int [] (decl [saved | const = 0]) (set! saved 1) saved)"
                "(defn f: int [] (set! (fetch) 1) 0)"
                "(defn f: void [x: Pair] (set! x saved))"
                "(defn f: void [] (decl [x = 0]) (run (fn: void [] (set! x 1))))"
                "(defn f: void [] (decl [x = 0]) (run (objc/block : void [] (set! x 1))))"
                "(defn f: void [x: int&] (set! x 1))"
                "(defn f: void [x: (const Count)] (set! x.n 1))"
                "(defn f: void [a: [[(const int) 2] 3]] (set-in! a [0 1] 1))"
                "(defn f: void [x: (> float const *)] (set! x 0 1f))"
                "(defn f: void [x: (> float * const [2])] (set! x 0 NULL))"
                "(decl [scale: (const float) | static = 1f]) (defn f: void [] (set! scale 2f))"
                "(defn f: void [p: (* (const float))] (set! *p 1f))"
                "(defn f: void [p: (* (const float))] (set! #*#&(get p 0) 1f))"
                "(defn f: void [p: (* (const float))] (set! p 0 1f))"
                "(decl [p: (* (const float)) | static]) (defn f: void [] (set! p 0 1f))"
                "(defn f: void [p: (* (const camera))] (set! p->x 1f))"
                "(defn f: void [p: (* (const Pair))] (set! p->x 1))"
                "(defn f: void [a: [(const (struct point)) 3]] (set-in! a [0 .x] 1))"
                "(defn f: void [a: [(const int) 3]] (set! (get a 0) 1))"
                "(defn f: void [out: [float 4]] (set! out 0 1))"
                "(defn f: void [a: [(const int) 3]] (set! a 0 1))"
                "(defn f: void [a: (* [(const int) 2])] (set-in! a [0 1] 0))"
                "(defn f: void [a: [int 2 2]] (set! a 0 (get a 1)))"
                "(defn f: void [] (decl [n = 2]) (dotimes [i n] (break)))"
                "(defn f: int [] (decl [a: [(const int) 1] = [1]]) (set! a 0 2) (get a 0))"
                "(defn f: int [x: int] (decl [y: int | const = 1]) (set! y x) y)"
                "(defn f: void [out: [int 4]] (set! out 0 1.0))"
                "(defn f: int [] (dotimes [i 2] (set! i 1)) 1)"
                "(defn f: int [] (decl [x | static = 1]) (set! x 1.5) x)"
                "(defn f: void [] (decl [row: (& (const Row)) = source]) (set! row.count 1))"
                "(defn f: void [state: (& (const Status))] (set! state.value 2))"
                "(defn f: void [rows: (& (const Rows))] (set-in! rows [0 .count] 7))"
                "(defn f: void [] (doseq [x: int, items] (set! x 1)))"]]
    (assert (str/includes? (compiler/emit :mm (read-forms body) {}) " = ") body))
  (let [emit #(compiler/emit :c (read-forms %) {})
        source (fs/file dir "assign.c")
        exe (fs/file dir "assign")
        code (emit "(defn advance: int [n: int]
                      (decl [count | static = 0])
                      (decl [step | const = 1])
                      (decl [x: int = n])
                      (set! n (clo/infix \"+\" n step))
                      (set! x (clo/infix \"+\" n count))
                      (set! count (clo/infix \"+\" count 1))
                      x)")]
    (assert (str/includes? (emit "(defn f: int [] (decl [x | API \"section\" MORE const = 1]) x)")
                           "API \"section\" MORE const int x = 1;"))
    (assert (str/includes? (emit "(defn f: int [] (decl [j: (const int) = 1]) j)")
                           "const int j = 1;"))
    (doseq [kind [:c :cpp :m :mm :h :metal :glsl]]
      (assert (fails? #(compiler/compile-source (compiler/dialect kind) "(defn f: int [] (let [x 1] x))")))
      (let [text (compiler/emit kind (read-forms "(defn f: int [] (decl [a | const = 1]) (decl [b | const = 2]) (clo/infix \"+\" a b))" kind) {})]
        (assert (str/includes? text "const int a = 1;") text)
        (assert (str/includes? text "const int b = 2;") text)))
    (assert (str/includes? (emit "(defn f: void [p: int*] (decl [q: (> int * const) = p]) (set! *q 1))")
                           "int *const q = p;"))
    (spit source (str code "int main(void) { return advance(1) != 2 || advance(1) != 3; }"))
    (run {} "cc" "-std=c99" source "-o" exe)
    (run {} exe)
    (doseq [input ["(defn f: void [] (decl [n | const = 1]) (set! n 2))"
                   "(defn f: void [p: (> int const *)] (set! *p 2))"
                   "(defn f: void [] (decl [a: [int 2]]) (set! a a))"]]
      (spit source (emit input))
      (let [{:keys [exit err]} (p/shell {:continue true :shutdown p/destroy :err :string}
                                        "clang" "-std=c99" "-fsyntax-only" (str source))]
        (assert (and (pos? exit) (re-find #"const|assignable" err)) err)))))

;;——————————————————————————————————————————————————————————————————————————————
;; Declaration specifiers and aliases
;;——————————————————————————————————————————————————————————————————————————————

(defn generic-tests []
  (let [swift (compiler/load-language "swift")
        emit (fn [kind source] (compiler/compile-source (compiler/dialect kind) source))
        expression (fn [kind source]
                     (example-output (compiler/dialect kind) {:context "expression" :text source}))]
    (doseq [kind [:cpp :mm :metal]]
      (assert (= "Point{}" (expression kind "(init [] : Point)")))
      (assert (= "Point{x, y}" (expression kind "(init [x y] : Point)"))))
    (doseq [kind [:c :m :h]]
      (assert (= "(Point){x, y}" (expression kind "(init [x, y] : Point)")))
      (assert (= "(struct Point){x, y}" (expression kind "(init [x y] : (struct Point))"))))
    (doseq [kind [:c :m :cpp :mm :h :metal]
            bad ["(init : Point x y)" "(init x : Point)" "(init [x] Point)" "(init [x] : Point y)"]]
      (assert (fails? #(expression kind bad)) [kind bad]))
    (doseq [kind [:cpp :mm :h]]
      (assert (fails? #(expression kind "(clo/infix \"+\" [1 2] 3)")))
      (assert (= "draw({{1, 2}, {3, 4}})" (expression kind "(draw [[1 2] [3, 4]])"))))
    (doseq [kind [:c :m]]
      (assert (fails? #(expression kind "(draw [1 2])"))))
    (doseq [kind [:cpp :mm :h :metal]]
      (assert (= "mode::read_only" (expression kind "mode::read-only")))
      (assert (= "ns::clock::now()" (expression kind "(ns::clock::now)")))
      (assert (= "ns::state.reset()" (expression kind "(ns::state.reset)")))
      (assert (= "ns::make<ns::Item>()" (expression kind "(<ns::make ns::Item>)")))
      (assert (= "ns::Point{x, y}" (expression kind "(init [x, y] : ns::Point)")))
      (doseq [bad ["filter/linear" "(std/move x)" "(std.chrono/milliseconds 2)"
                   "(<std/max int> a b)" "(<Box ns/Item>)" "ns:::value" "ns::"]]
        (assert (fails? #(expression kind bad)) [kind bad])))
    (doseq [kind [:c :m :glsl]]
      (assert (fails? #(expression kind "access::read")))
      (assert (fails? #(expression kind "(std::move x)"))))
    (assert (= "texture2d<float, access::read> sample(texture2d<float, access::read> x) {\n  return x;\n}\n"
               (emit :metal "(defn sample: <texture2d float access::read>
                               [x: <texture2d float access::read>] x)")))
    (let [source "#?(:metal filter::linear :cpp std::memory_order::relaxed :c linear)"]
      (assert (= "filter::linear" (expression :metal source)))
      (assert (= "std::memory_order::relaxed" (expression :cpp source)))
      (assert (= "linear" (expression :c source))))
    (doseq [kind [:cpp :mm :h]]
      (assert (= "void use(gfx::Point &p, gfx::Point *q);\n"
                 (emit kind "(decl use: void [p: gfx::Point&, q: gfx::Point*])")))
      (assert (= "use((&gfx::point), gfx::ptr->x)" (expression kind "(use &gfx::point gfx::ptr->x)")))
      (assert (= "using std::clamp;\n" (emit kind "(using std::clamp)")))
      (assert (= "using std::abs, math::detail::unit_vector;\n"
                 (emit kind "(using std::abs math::detail::unit-vector)")))
      (doseq [bad ["(using)" "(using sin)" "(using std::sin cos)" "(using std::sin : int)"
                   "(using std::sin.x)" "(using std::cos 1)" "(using Name: int extra)"]]
        (assert (fails? #(emit kind bad)) [kind bad]))
      (assert (fails? #(emit kind "(using Items: (std/vector int))")))
      (assert (fails? #(emit kind "(using Item: Items/value_type)")))
      (assert (= (emit kind "(using Rows: (std::array (Box int) 2))")
                 (emit kind "(using Rows: <std::array <Box int> 2>)")))
      (assert (= "new Pair<int, float>(x, y)" (expression kind "(cpp/new <Pair int float> x y)")))
      (assert (= "obj.make<Box<int>>()" (expression kind "(<obj.make <Box int>>)")))
      (assert (= "foo->bar()" (expression kind "(foo->bar)")))
      (assert (= "using P = Box<const float *>;\n"
                 (emit kind "(using P: <Box (> float const *)>)")))
      (assert (= "p->make<int>(x)" (expression kind "(<p->make int> x)")))
      (assert (= "std::max<int>(a, b)" (expression kind "(<std::max int> a b)")))
      (assert (str/includes? (emit kind "(defn f: void [] (<run int>))") "run<int>();")))
    (assert (= "array<float, 2>{a, b}" (expression :metal "(init [a, b] : <array float 2>)")))
    (assert (= "Box<float>(x)" (expression :metal "(<Box float> x)")))
    (assert (= "let xs: Set<Int> = Set<Int>()\n"
               (compiler/compile-source swift "(decl [xs: <Set Int> | let = (<Set Int>)])")))
    (assert (= "typealias ResultSet = Result<Set<Int>, Error>\n"
               (compiler/compile-source swift "(deftypealias ResultSet <Result <Set Int> Error>)")))
    (doseq [kind [:m :mm :h]]
      (assert (= "typedef NSArray<NSString *> *Names;\n"
                 (emit kind "(typedef Names: (* <NSArray NSString*>))"))))
    (doseq [kind [:c :glsl]]
      (assert (fails? #(read-forms "<Box int>" kind)))
      (assert (= '[ok] (read-forms (str "#?(:cpp <Box int> " kind " ok)") kind))))
    (doseq [bad ["#<Box int>" "<Box>" "<Box <Pair>>" "<Box <Pair int>" "<Box int]"]]
      (assert (fails? #(read-forms bad :cpp)) bad))
    (assert (fails? #(emit :m "(typedef Names: <NSArray 1>)")))
    (assert (fails? #(compiler/compile-source swift "(decl [x: <Set 2> | let = nil])")))
    (doseq [kind (keys compiler/dialects)]
      (assert (= '[(< a b) (<= a b) (> a b) (>= a b) (clo/-> x f)]
                 (read-forms "(< a b) (<= a b) (> a b) (>= a b) (clo/-> x f)" kind)) kind))
    (assert (= "std::max<int>((a < b), (a > b))"
               (expression :cpp "(<std::max int> (clo/infix \"<\" a b) (clo/infix \">\" a b))")))
    (let [[t & rest] (read-forms "<Box <Pair int>> (clo/infix \">\" x y) (>> x 1) p->x" :cpp)]
      (assert (= 17 (:end-col (meta t))))
      (assert (= rest (read-forms "(clo/infix \">\" x y) (>> x 1) p->x" :cpp))))))

(defn declaration-comma-tests []
  (let [emit #(compiler/compile-source (compiler/dialect %1) %2)]
    (doseq [kind [:c :cpp :m :mm :h :glsl :metal]
            params ["x: int y: int" "x, y: int" "x: int," ",x: int" "x: int,, y: int"]]
      (assert (fails? #(emit kind (str "(defn f: int [" params "] x)"))) [kind params]))
    (doseq [kind [:swift :java :cs]]
      (assert (fails? #(emit kind "(defclass C [x: int y: int])")) kind)
      (assert (fails? #(emit kind "(defclass C [x: int = 1 y: int = 2])")) kind)
      (assert (fails? #(emit kind "(defclass C [x y: int = 0])")) kind)
      (assert (emit kind (if (= kind :swift)
                           "(defclass C [x y: int | let, z: int | let = 0])"
                           "(defclass C [x y: int, z: int = 0])")) kind))
    (doseq [kind [:js :lua :py]]
      (assert (emit kind "(defn f [x, y] x)") kind)
      (doseq [params ["x y" "x,, y" "x," ",x"]]
        (assert (fails? #(emit kind (str "(defn f [" params "] x)"))) [kind params])))
    (doseq [[kind source]
            [[:swift "(defn f [x: Int :by y: Int])"]
             [:swift "(defn f [x y: Int = 0])"]
             [:swift "(defn f [x: Int = 0 y: Int = 1])"]
             [:swift "(decl [f = (fn [x y] x)])"]
             [:java "(defclass A (f: void [x: int y: int]))"]
             [:cs "(defclass A (f: void [x: int y: int]))"]
             [:cs "(defclass A (f: void [x y: int = 0]))"]
             [:py "(defn f [x y: int = 0] x)"]
             [:js "(defn f [x = 0 y = 1] x)"]]]
      (assert (fails? #(emit kind source)) source))
    (assert (str/includes? (emit :swift "(defn f [x: Int, :by y: Int = 0])")
                           "func f(x: Int, by y: Int = 0)"))
    (assert (str/includes? (emit :swift "(defn f [x y: Int, :by z: Int])")
                           "func f(x: Int, y: Int, by z: Int)"))))

(defn grouped-name-tests []
  (let [languages (assoc compiler/dialects :swift (compiler/load-language "swift"))
        emit (fn [kind source] (compiler/compile-source (languages kind) source))
        equivalent (fn [kind grouped expanded]
                     (assert (= (emit kind grouped) (emit kind expanded)) [kind grouped]))]
    (doseq [kind [:c :cpp :h :m :mm :glsl :metal]]
      (equivalent kind "(defn sum: float [a b c: float] (clo/infix \"+\" a b c))"
                       "(defn sum : float [a : float, b: float, c: float] (clo/infix \"+\" a b c))")
      (equivalent kind "(defn sum: float [x y: float, n: int] (clo/infix \"+\" x y n))"
                       "(defn sum: float [x: float, y: float, n: int] (clo/infix \"+\" x y n))")
      (equivalent kind "(defn f: void [] (decl [a b: int]))"
                       "(defn f: void [] (decl [a: int]) (decl [b: int]))"))
    (equivalent :swift "(defn add: Int [x y: Int] (clo/infix \"+\" x y))"
                       "(defn add: Int [x: Int, y: Int] (clo/infix \"+\" x y))")
    (equivalent :cpp "(defn f: void [] (decl [x y: int | volatile]))"
                     "(defn f: void [] (decl [x: int | volatile]) (decl [y: int | volatile]))")
    (equivalent :h "(decl [a b: float* | extern])"
                   "(decl [a: float* | extern]) (decl [b: float* | extern])")
    (equivalent :c "(decl [a b: int | static])"
                   "(decl [a: int | static]) (decl [b: int | static])")
    (equivalent :m "(objc/interface Pair: NSObject [a b: int])"
                   "(objc/interface Pair: NSObject [a: int, b: int])")
    (equivalent :swift "(defstruct Pair [x y: Int | var, a b: Float | let])"
                       "(defstruct Pair [x: Int | var, y: Int | var, a: Float | let, b: Float | let])")
    (equivalent :swift "(defn f: Int [x y: Int, :by z: Int] (clo/infix \"+\" x y z))"
                       "(defn f: Int [x: Int, y: Int, :by z: Int] (clo/infix \"+\" x y z))")
    (equivalent :swift "(defn f [] (decl [a b: Int | var]))"
                       "(defn f [] (decl [a: Int | var]) (decl [b: Int | var]))")
    (doseq [[kind source] [[:c "(defn f: void [a a: int] (return))"]
                           [:c "(decl [x y: int = 1])"]
                           [:c "(defn f: void [] (decl [x y: int]) (decl [y: int]))"]
                           [:c "(defstruct Pair [a b :])"]
                           [:glsl "(decl [x y: float*])"]
                           [:metal "(defn f: float [^{:metal \"stage_in\"} x y: float] x)"]
                           [:swift "(defn f [:by a b: Int] (print a))"]
                           [:swift "(defn f [_ a b: Int] (print a))"]]]
      (assert (fails? #(emit kind source)) source))))

(defn specifier-tests []
  (let [source "(ns test.h {:outputs [:h]})
                (decl read-count: int | extern \"C\" API [])
                (decl [samples: [float 4] | extern])
                (decl [slots: [int 4] | DATA \"section\" ALIGN])
                (defn read-count: int | extern \"C\" API []
                  (decl [step | const = 1])
                  (decl [n | LOCAL volatile = 1])
                  (set! n (clo/infix \"+\" n step))
                  n)
                (defn plain: int [] 0)"
        module (compiler/read-module source)
        emit #(:code (first (compiler/compile-module module "test.h.clo" %)))
        code (emit {:standalone true})]
    (assert (= code (emit {})))
    (doseq [line ["extern \"C\" API int read_count(void);"
                  "extern float samples[4];"
                  "DATA \"section\" ALIGN int slots[4];"
                  "extern \"C\" API int read_count(void) {"
                  "  const int step = 1;"
                  "  LOCAL volatile int n = 1;"
                  "int plain(void) {"]]
      (assert (some #{line} (str/split-lines code)) code)))
  (let [source "(ns shared {:outputs [:h :glsl]})
                #?@(:h [##(include :<> \"math.h\") ##(include :<> \"stdbool.h\")])
                (defn half: double | #?@(:h [static inline]) [x: double]
                  (clo/infix \"*\" x #?(:h 0.5 :glsl 0.25)))"
        [header shader] (map :code (compiler/compile-module (compiler/read-module source) "shared.clo" {}))]
    (assert (str/includes? header "#include <math.h>\n#include <stdbool.h>") header)
    (assert (str/includes? header "static inline double half(double x)") header)
    (assert (str/includes? header "0.5"))
    (assert (str/starts-with? shader "double half(double x)") shader)
    (assert (str/includes? shader "0.25")))
  (assert (= '[[x y] z] (read-forms "#?(:c [x y]) #?@(:c [z] :h [ignored])" :c)))
  (assert (= [:glsl] (read-forms "#?(:c :glsl :glsl :c)" :c)))
  (doseq [bad ["#?()" "#?(:c)" "#?(:c a :c b)" "#?(:c a :glsl)" "#?(:c x y)" "#?@(c [a])" "#?@(:c :static)"]]
    (assert (try (read-forms bad :c) false (catch clojure.lang.ExceptionInfo _ true)) bad)))

(defn alias-tests []
  (let [source "(ns example {:outputs [:h :glsl]})
                #?(:h ##(define real double) :glsl ##(define real float))
                #?(:h ##(define blend fmax) :glsl ##(define blend max))
                (defn f: real [x: real] (blend x 2.0))
                ##(undef blend)
                ##(undef real)"
        [header shader] (map :code (compiler/compile-module (compiler/read-module source) "example.clo" {}))]
    (assert (str/starts-with? header "#define real double\n") header)
    (assert (str/starts-with? shader "#define real float\n") shader)
    (assert (str/includes? header "#define blend fmax") header)
    (assert (str/includes? shader "#define blend max") shader)
    (doseq [output [header shader]]
      (assert (str/ends-with? output "#undef real\n") output)
      (assert (str/includes? output "real f(real x)") output)
      (assert (str/includes? output "return blend(x, 2.0);") output)
      (assert (str/includes? output "#undef blend") output))))

;;——————————————————————————————————————————————————————————————————————————————
;; Test runner
;;——————————————————————————————————————————————————————————————————————————————

(defn post-test-loop-tests []
  (let [swift (compiler/load-language "swift")
        emit (fn [kind source]
               (example-output (if (= kind :swift) swift (compiler/dialect kind))
                               {:context "statement" :text source}))]
    (doseq [kind [:c :cpp :h :m :mm :glsl :metal :cs :java :js]]
      (assert (= "do {\n  step();\n} while (ready);" (emit kind "(do (step) :while ready)")) kind)
      (assert (str/includes? (emit kind "(if ok (do (step) :while ready) (stop))")
                             "} while (ready);") kind))
    (doseq [[kind source] [[:c "(do :while ready)"]
                           [:js "(do (step) :while)"]
                           [:cs "(do (step) :while ready (stop))"]
                           [:java "(do (step) :while a :while b)"]
                           [:lua "(repeat (step) :while ready)"]
                           [:swift "(repeat (step) :until done)"]
                           [:py "(do (step) :while ready)"]
                           [:cs "(cs/do-while ready (step))"]
                           [:java "(java/do-while ready (step))"]
                           [:c "(clo/do-while (step) :while ready)"]]]
      (assert (fails? #(emit kind source)) [kind source]))
    (assert (str/includes? (emit :c "(do (continue) (break) :while false)") "break;"))))

(defn iteration-tests []
  (let [swift (compiler/load-language "swift")]
    (doseq [d (conj (vec (vals compiler/dialects)) swift)
            op '[dotimes doseq]
            :when (get-in d [:statements op])]
      (let [kind (:id d)
            emit (fn [code]
                   (compiler/compile-source d
                     (case kind
                       (:java :cs) (str "(defclass Demo (Run: void [] " code "))")
                       (:kt :swift :lua :py :js) (str "(defn run [] " code ")")
                       (str "(defn run: void [] " code ")"))))
            [outer inner] (cond
                            (= op 'dotimes) ["i 3" "j 4"]
                            (= kind :swift) ["i rows" ":case [j | let] cols"]
                            (#{:lua :py :js} kind) ["i rows" "j cols"]
                            (#{:java :cs :kt} kind) ["i rows" "j: int cols"]
                            :else ["i: int rows" "j: int cols"])
            loop-form #(str "(" op " [" outer " " % "] (visit i j))")
            local (case kind :swift "a: Int i" (:lua :py :js) "a i" "a: int i")
            suffix (case kind :swift ": Int | let" :kt ": Int | val" :js " | const" :lua " | local" :py "" ": int")
            decl (str "[a" suffix " = i, b" suffix " = (clo/infix \"+\" a 1)]")
            short (str "(" op " [" outer " :when ready " inner " :while (clo/infix \"<\" j i)] (visit i j))")
            negation (if (#{:lua :py} kind) "not" "!")
            nested (str "(" op " [" outer "] (when ready ("
                        op " [" inner "] (when (clo/prefix \"" negation "\" (clo/infix \"<\" j i)) (break)) (visit i j))))")]
        (assert (= (emit short) (emit nested)) [kind op])
        (when (= op 'dotimes)
          (let [computed (emit "(dotimes [i (rows) j (clo/infix \"+\" i 1)] (visit i j))")]
            (assert (str/includes? computed "rows()") [kind computed])
            (assert (= computed (emit "(dotimes [i (rows)] (dotimes [j (clo/infix \"+\" i 1)] (visit i j)))"))
                    [kind computed])))
        (assert (= (emit (loop-form (str ":when ready :decl " decl " " inner " :while (clo/infix \"<\" j b)")))
                   (emit (str "(" op " [" outer "] (when ready (decl " decl ") ("
                              op " [" inner "] (when (clo/prefix \"" negation "\" (clo/infix \"<\" j b)) (break)) (visit i j))))")))
                [kind op :decl])
        (doseq [bad [":when" ":while" ":decl" ":decl []" ":decl x" (str ":let [" local "]") ":unknown x"]]
          (assert (fails? #(emit (loop-form bad))) [kind op bad]))))))

(defn method-call-tests []
  (let [source "#?(:lua camera:Apply :java this::accept)"
        emit #(example-output (compiler/dialect %1) {:context "expression" :text %2})]
    (assert (= [(symbol "camera:Apply")] (compiler/read-forms source :lua)))
    (assert (= [(symbol "this::accept")] (compiler/read-forms source :java)))
    (assert (= "this::accept" (emit :java source)))
    (assert (= "sink.target::accept" (emit :java "sink.target::accept")))
    (assert (= "camera:Apply()" (emit :lua "(camera:Apply)") (emit :lua "(call camera :Apply)")))
    (assert (= "scene.camera:Apply(pitch)" (emit :lua "(scene.camera:Apply pitch)")))
    (assert (= "get_camera():apply_now(pitch):render()"
               (emit :lua "(clo/-> (get-camera) (call :apply-now pitch) (call :render))")))
    (assert (= "camera.Apply(\"pitch\")" (emit :lua "(call camera .Apply :pitch)")))
    (assert (= "camera[\"Apply\"]" (emit :lua "(get camera :Apply)")))
    (doseq [name ["a:" "a::" "a:::b"]]
      (assert (fails? #(compiler/read-forms name :lua)) name))
    (doseq [kind [:java :cs :py :js :c :cpp]]
      (assert (fails? #(emit kind "(camera:Apply x)")) kind))
    (doseq [kind [:lua :cs :py :js :c :m :glsl]]
      (assert (fails? #(emit kind "this::accept")) kind))
    (doseq [kind [:cpp :mm :h :metal]]
      (assert (fails? #(emit kind "sink.target::accept")) kind))
    (doseq [bad ["camera:Apply" "(camera:Apply:again)" "(lua/call camera .Apply)"]]
      (assert (fails? #(emit :lua bad)) bad)))
  (doseq [kind [:java :cs :py :js :lua]]
    (let [emit #(example-output (compiler/dialect kind) {:context "expression" :text %})]
      (assert (= "source().read().take(2)"
                 (emit "(clo/-> (source) (call .read) (call .take 2))")
                 (emit "(call (call (source) .read) .take 2)")) kind)
      (assert (= "source().read.take(2)" (emit "(clo/-> (source) (get .read) (call .take 2))")) kind)
      (assert (= "items.take(2)" (emit "(items.take 2)")) kind)
      (doseq [bad ["(.read x)" "(clo/-> x .read)" "(clo/-> x (.take 2))"]]
        (assert (fails? #(emit bad)) [kind bad])))))

(defn optional-access-tests [dir]
  (let [cs (compiler/dialect :cs)
        swift (compiler/load-language "swift")
        emit #(example-output %1 {:context "expression" :text %2})]
    (doseq [dialect [cs swift]]
      (assert (= "obj?.foo" (emit dialect "obj?.foo") (emit dialect "(get obj ?.foo)")
                 (emit dialect "(get-in obj [?.foo])")))
      (assert (= "obj?.foo(x)" (emit dialect "(obj?.foo x)") (emit dialect "(call obj ?.foo x)")
                 (emit dialect "(call-in obj [?.foo] x)")))
      (assert (= "fetch()?.foo" (emit dialect "(get (fetch) ?.foo)")))
      (assert (= "fetch()?.link.open" (emit dialect "(get (fetch) ?.link.open)")))
      (assert (= "fetch()?.foo(x)" (emit dialect "(call (fetch) ?.foo x)")))
      (assert (= "(obj?.foo ?? fallback)" (emit dialect "(?? obj?.foo fallback)")))
      (assert (= "rows?[i]" (emit dialect "(get-in rows [? i])")))
      (assert (= "fetch()?.rows[i]?.foo(x)"
                 (emit dialect "(call-in (fetch) [?.rows i ?.foo] x)")))
      (doseq [bad ["(get obj ?)" "(call obj !)" "(get-in obj [])" "(get-in obj [i ?])"
                   "(get-in obj [? ?.foo])" "(call-in obj [? ? i])"]]
        (assert (fails? #(emit dialect bad)) [(:id dialect) bad])))
    (assert (= "(obj as string)?.Length" (emit cs "(get (as obj string) ?.Length)")))
    (assert (fails? #(emit cs "(cs/maybe-get (as obj string) .Length)")))
    (assert (= "rows![i]" (emit swift "(get-in rows [! i])")))
    (doseq [bad ["(get-in rows [! i])" "(call-in x [.f ?])" "x!.y" "x??.y" "(new X?.Y)"]]
      (assert (fails? #(emit cs bad)) bad))
    (when (and (fs/which "mcs") (fs/which "mono"))
      (let [source (fs/file dir "Access.cs")
            exe (fs/file dir "Access.exe")]
        (spit source
          (compiler/compile-source cs
            "(defclass Access
               (Volume: [float,,] | static [volume: [float, ,]] (return volume))
               (Rows: [[int,]] | static [] (return (cs/array [int,] 2)))
               (Main: int | static []
                 (decl [obj: object = 42])
                 (decl [i = 0])
                 (decl [text = (?? (call (as obj string) ?.Substring (++ i)) \"ok\")])
                 (decl [rows = (cs/array-of [text])])
                 (decl [size = (?? (get-in rows [? i ?.Length]) 0)])
                 (return (if (clo/infix \"&&\" (clo/infix \"==\" i 0) (clo/infix \"==\" size 2)) 0 1))))"))
        (run {} "mcs" "-warnaserror" (str "-out:" exe) source)
        (run {} "mono" exe)))))

(defn string-tests []
  (let [emit #(example-output (compiler/dialect %1) {:context "expression" :text %2})]
    (doseq [kind [:swift :java :kt :cs :js :py :lua]]
      (let [code (emit kind "(str (firstPart) \":\" (lastPart))")]
        (assert (= ["firstPart()" "lastPart()"] (re-seq #"\w+Part\(\)" code)) [kind code]))
      (assert (str/includes? (emit kind "(str)") "\"\"") kind)
      (assert (= (emit kind "(str 42)") (emit kind (str "#?(" kind " (str 42))"))) kind))
    (assert (= "\"\\(1)\\(2)\"" (emit :swift "(str 1 2)")))
    (assert (= "\"nil\"" (emit :swift "(str nil)")))
    (assert (= "\"\\$price=${n}kg\"" (emit :kt "(str \"$price=\" n \"kg\")")))
    (assert (= "(\"\" + 1 + 2)" (emit :java "(str 1 2)")))
    (assert (= "string.Concat(new object[] { 1, 2 })" (emit :cs "(str 1 2)")))
    (assert (= "(tostring(42))" (emit :lua "(str 42)")))
    (assert (fails? #(emit :c "(str x)")))
    (let [error (try (emit :swift "\"score: \\(score)\"") nil
                     (catch clojure.lang.ExceptionInfo e e))]
      (assert (str/includes? (ex-message error) "(str ...)"))
      (assert (= [1 1] ((juxt :row :col) (ex-data error)))))))

(defn annotation-modifier-tests []
  (doseq [[kind old] [[:kt "(defclass X [@Volatile a: Int | private var = 0])"]
                      [:java "(defclass X @Override (run: void []))"]
                      [:cs "#[Obsolete] (defclass X)"]
                      [:swift "@MainActor (defclass X [])"]
                      [:swift "(defclass X [@State n: Int | var = 0])"]]]
    (let [error (try (compiler/compile-source (compiler/dialect kind) old) nil
                     (catch Exception e e))]
      (assert (and error (str/includes? (ex-message error) "after |")) old)))
  ;; A conditional can supply an annotation and a substitution can omit the next word.
  (let [source "#clo {:langs [:kt :swift]
                         :subs {access [private ,]
                                Volatile [Other Other]}}
                (defclass X
                  [a: Int | #?(:kt @Volatile :swift @MainActor) access var = 0,
                   b: Int | #?@(:kt [private @Volatile] :swift [@MainActor private]) var = 1])"
        [kt swift] (compiler/compile-module (compiler/read-module source) "X.clo" {:standalone true})]
    (assert (str/includes? (:code kt) "@Volatile private var a: Int = 0\n  private @Volatile var b: Int = 1"))
    (assert (str/includes? (:code swift) "@MainActor var a: Int = 0\n  @MainActor private var b: Int = 1")))
  (doseq [[kind input expected]
          [[:kt "(defclass X [a: Int | @Volatile private var = 0, b: Int | @Volatile private var = 0])"
            "@Volatile private var a: Int = 0\n  @Volatile private var b: Int = 0"]
           [:kt "(defn f | @(Suppress \"unused\") private @Synchronized [])"
            "@Suppress(\"unused\") private @Synchronized fun f()"]
           [:java "(defclass X [a: int | private @Deprecated volatile])"
            "private @Deprecated volatile int a;"]
           [:java "(defclass X (f: void | @Deprecated [n: int | @Deprecated final]))"
            "@Deprecated void f(@Deprecated final int n)"]
           [:cs "(defclass X [a: int | #?(:cs #[Obsolete]) private static])"
            "[Obsolete] private static int a;"]
           [:cs "(defclass X (F: void | #[(Obsolete \"old\")] public [n: int | #[In]]))"
            "[Obsolete(\"old\")]\n  public void F([In] int n)"]
           [:swift "(defclass X [n: Int | @MainActor (private set) var = 0])"
            "@MainActor private(set) var n: Int = 0"]
           [:swift "(defn f | @MainActor private async throws [_ cb: @escaping (fn: Void [])])"
            "@MainActor private func f(_ cb: @escaping () -> Void) async throws"]
           [:swift "(decl [n: Int | @MainActor private var = 0])"
            "@MainActor private var n: Int = 0"]
           ;; Leave invalid ordering visible to the target compiler.
           [:swift "(defclass X [n: Int | private @MainActor var = 0])"
            "private @MainActor var n: Int = 0"]
           [:cs "(defclass X [a: int | private #[A] static])" "private [A] static int a;"]]]
    (let [code (compiler/compile-source (compiler/dialect kind) input)]
      (assert (str/includes? code expected) [kind code]))))

(defn function-modifier-tests []
  (doseq [[kinds form expected]
          [[[:c :cpp :m] "(defn reset: void [])" "void reset(void) {\n}\n"]
           [[:m] "(objc/implementation Box (reset: void []))" "@implementation Box\n- (void)reset {\n}\n@end\n"]
           [[:glsl :metal] "(defn reset: void [])" "void reset() {\n}\n"]
           [[:swift] "(defn reset: Void [])" "func reset() -> Void {}\n"]
           [[:js] "(defn reset [])" "function reset() {}\n"]
           [[:py] "(defn reset [])" "def reset():\n  pass\n"]
           [[:lua] "(defn reset [])" "local function reset() end\n"]]
          kind kinds]
    (assert (= expected (compiler/compile-source (compiler/dialect kind) form)) kind))
  ;; Even modifiers unknown to Clo and conflicting access levels reach the host.
  (doseq [[kind form expected] [[:java "(defclass X (f: void | custom private public []))"
                                 "custom private public void f()"]
                                [:cs "(defclass X (F: void | custom private public []))"
                                 "custom private public void F()"]
                                [:kt "(defclass X (f | custom private public []))"
                                 "custom private public fun f()"]
                                [:swift "(defclass X [] (f | custom private public []))"
                                 "custom private public func f()"]]]
    (let [emit #(compiler/compile-source (compiler/dialect kind) %)]
      (assert (str/includes? (emit form) expected) kind)
      (assert (fails? #(emit (str/replace form "custom" "custom |"))) kind)))
  (let [source "(#?(:kt decl :swift defn) read: Int | #?(:kt expect :swift nonisolated) [] #?(:swift 1))"]
    (assert (= "expect fun read(): Int\n" (compiler/compile-source (compiler/dialect :kt) source)))
    (assert (str/starts-with? (compiler/compile-source (compiler/dialect :swift) source)
                              "nonisolated func read() -> Int"))))

(defn kotlin-tests [dir]
  (let [source "#clo
                {:langs [:swift :kt]
                 :subs {strings [[String] <MutableList String>]
                        (list/empty) [[] (mutableListOf)]
                        (list/add xs item) [(call xs .append item) (call xs .add item)]}
                 :opts {:swift {:auto-arg-labels? false}}}
                (defclass Labels
                  [items: strings | var = (list/empty)]
                  (add [s: String]
                    (when (clo/infix \"==\" s \"yes\") (list/add items s))))
                #?(:kt (defclass Relay :constructor [report: (fn: Unit [String]) | private val]
                         :extends (Thread)
                         [line: String | @Volatile private lateinit var]
                         (init (set! line \"ready\"))
                         (run | @Synchronized override []
                           (try
                             (report line)
                             (catch Exception e (throw e))
                             (finally (set! line \"done\"))))))
                #?(:kt (defn main []
                        (decl [labels | val = (Labels),
                               word: String? | val = \" yes \",
                               relay | val = (Relay (fn [text] (check (clo/infix \"==\" text \"ready\")))),
                               job | val = (object Runnable (run | override [] (relay.run)))])
                        (job.run)
                        (check (clo/infix \"==\" 0u 0U))
                        (check (clo/infix \"==\" 0xFFFF_FFFF_FFFF_FFFFuL 18446744073709551615UL))
                        (check (clo/infix \"==\" 0b1010u 10u))
                        (dotimes [i 4]
                          (case i
                            0, 2 (labels.add (?: (call word ?.trim) \"\"))
                            (labels.add \"no\")))
                        (println (str labels.items.size 1 \"$\"))))"
        [swift kt] (compiler/compile-module (compiler/read-module source) "Labels.clo" {:standalone true})
        code (:code kt)]
    (assert (= ["Labels.swift" "Labels.kt"] (map :filename [swift kt])))
    (assert (str/includes? (:code swift) "items.append(s)"))
    (assert (str/includes? code "var items: MutableList<String> = mutableListOf()"))
    (assert (str/includes? code "labels.add((word?.trim() ?: \"\"))"))
    (assert (str/includes? code "if ((s == \"yes\"))"))
    (assert (str/includes? code "0, 2 ->"))
    (when (and (fs/which "kotlinc") (fs/which "java"))
      (let [file (fs/file dir "Labels.kt")
            jar (fs/file dir "labels.jar")]
        (spit file code)
        (run {} "kotlinc" file "-Werror" "-include-runtime" "-d" jar)
        (assert (= "21$\n" (:out (run {} "java" "-jar" jar)))))))
  (let [src "#clo {:langs [:java :kt]}
             #?(:java (defclass A [n: int | @Deprecated])
                :kt (defclass A :constructor [n: Int | private val]
                      [ready | @Volatile var = false]
                      (init (set! ready (clo/infix \">\" n 0)))
                      (read: Int | @Synchronized @(Suppress \"unused\") [] (return n))))"
        [java kt] (compiler/compile-module (compiler/read-module src) "A.clo" {:standalone true})]
    (assert (str/includes? (:code java) "@Deprecated"))
    (assert (str/includes? (:code kt) "@Volatile var ready = false"))
    (assert (str/includes? (:code kt) "@Synchronized @Suppress(\"unused\") fun read")))
  (let [emit #(compiler/compile-source (compiler/dialect :kt) %)]
    (doseq [bad ["0ul" "1Lu" "2uu" "3.0u" "4e2U" "0b2u" "0x_FFu" "1_u" "01u"]]
      (assert (fails? #(emit (str "(decl [n | val = " bad "])"))) bad))
    (assert (str/includes? (emit "(defclass C (init [] (print this::init)))") "fun init()"))
    (assert (= "public external fun read(): Int\n" (emit "(decl read: Int | public external [])")))
    (assert (= "@Test custom fun reset()\n" (emit "(decl reset | @Test custom [])")))
    ;; The Kotlin compiler diagnoses an expect implementation. Clo preserves the body.
    (assert (= "expect fun reset() {}\n" (emit "(defn reset | expect [])")))
    (assert (= "actual fun reset() {}\n" (emit "(defn reset | actual [])")))
    (assert (str/includes? (emit "(defclass C | abstract (decl f | protected abstract []))")
                           "protected abstract fun f()\n"))
    (doseq [bad ["@Test" "(defclass C :constructor nil)" "(defobject O :constructor [])"
                 "(defclass C :extends B)" "(defclass C :constructor [n: Int | private])"
                 "(defclass C [name: String | lateinit])" "(defn f [] (try (run)))"
                 "(defn f [] (try (run) (finally) (catch Exception e)))"
                 "(defn f [] (call (fn [a b] a) .invoke))"
                 "(decl [n | let = 1])" "(decl [n | val var = 1])" "(decl [n | val])"
                 "(defclass C [x: Int = 1 y: Int = 2])" "(defclass C : [])"
                 "(defn bad [x] (println x))" "(defn bad [x: Int | var] (println x))"
                 "(decl f | expect [] (work))" "(decl f | external [] (work))"
                 "(defclass C (decl f | abstract [] (work)))" "(defn f [] (case n))"]]
      (assert (fails? #(emit bad)) bad))))

(defn csharp-query-tests [dir]
  (let [emit #(compiler/compile-source (compiler/dialect :cs) %)
        wrap #(str "(defclass Query (Main: int | static [] " % "))")
        code (emit (str "(using System.Linq)"
                     (wrap "(decl [xs = (cs/array-of [1 2 3])])
                            (decl [query = (for [n xs :when (clo/infix \">\" n 1)
                                             m xs :when (clo/infix \"<\" m n)
                                             :decl [sum = (clo/infix \"+\" n m),
                                                    total = sum]]
                                         total)])
                            (set! (get xs 0) 0)
                            (decl [actual = (call query .ToArray)])
                            (decl [expected = (cs/array-of [2 3 5])])
                            (decl [squares = (clo/-> (for [x: int, xs :when (clo/infix \">\" x 0)] (clo/infix \"*\" x x))
                                             (call .ToList))])
                            (return (if (clo/infix \"&&\" (actual.SequenceEqual expected)
                                             (clo/infix \"==\" (squares.Sum) 13)) 0 1))")))]
    (assert (str/includes? code "var query = (from n in xs where (n > 1) from m in xs where (m < n) let sum = (n + m) let total = sum select total);"))
    (assert (str/includes? code "(from int x in xs where (x > 0) select (x * x)).ToList()"))
    (assert (str/includes? (emit (wrap "(return (call (for [x xs] x) .Count))"))
                           "return (from x in xs select x).Count();"))
    (doseq [bad ["(for [] x)" "(for (x xs) x)" "(for [x] x)" "(for (decl [x: int]) x)"
                 "(for [:when ok x xs] x)" "(for [x xs :when] x)" "(for [x xs :while ok] x)"
                 "(for [:decl [x = 1] y ys] x)" "(for [x xs :decl] x)" "(for [x xs :decl []] x)"
                 "(for [x xs :decl y] x)" "(for [x xs :decl [y]] y)" "(for [x xs :decl [y: int = x]] y)"
                 "(for [x xs :decl [y | const = x]] y)" "(for [x xs :decl [[y z] = x]] y)"
                 "(for [[x y] xs] x)" "(for [x xs] x y)" "(for [x xs])"
                 "(for :list [x xs] x)" "(for :array [x xs] x)"
                 "(for :set [x xs] x)" "(for :dict [x xs] {x x})"]]
      (assert (fails? #(emit (wrap (str "(decl [result = " bad "])")))) bad))
    (when (and (fs/which "mcs") (fs/which "mono"))
      (let [source (fs/file dir "Query.cs")
            exe (fs/file dir "Query.exe")]
        (spit source code)
        (run {} "mcs" "-warnaserror" (str "-out:" exe) source)
        (run {} "mono" exe)))))

(defn csharp-tests []
  (let [emit #(compiler/compile-source (compiler/dialect :cs) %)
        text (emit "(defclass X | #[A] #[B C]
                      [a b: int | readonly]
                      (F: void | static [x: [byte] | #[Out], y: (ref Y) | scoped]
                        (yield :break)))")
        mixed "#?@(:cs [(defclass X | #[A] [])] :m [#[obj :draw]] :py [(get a #[: 1:4])])"]
    (assert (str/includes? text "[A]\n[B, C]\nclass X"))
    (let [code (emit "#?(:cs (defclass T [p: [float,], q: [float , ,], r: [[int]], s: [[int,]]])
                         :js (decl [a | let = [1, , 3]]))")]
      (doseq [field ["float[,] p;" "float[,,] q;" "int[][] r;" "int[][,] s;"]]
        (assert (str/includes? code field) code)))
    (assert (str/includes? text "readonly int a, b;"))
    (assert (str/includes? text "[Out] byte[] x, scoped ref Y y"))
    (assert (fails? #(emit "(defclass X (F: void [] (let [x 1] (Visit x))))")))
    (assert (str/includes? text "yield break;"))
    (let [code (emit "(defclass X [flag: bool = false, n: int = limit]
                        (Run: bool [size: int = 4] (return (clo/infix \"==\" size n))))")]
      (doseq [fragment ["bool flag = false;" "int n = limit;" "bool Run(int size = 4)" "return (size == n);"]]
        (assert (str/includes? code fragment) fragment)))
    (doseq [bad ["(defclass X [a: int :init 1])" "(defclass X (Run: void [a: int | default 1]))"
                 "(defclass X [a b: int = 1])" "(defclass X [a: int =])"]]
      (assert (fails? #(emit bad)) bad))
    (let [source "#?(:cs ##(if DEBUG) :c ##(include :<> \"math.h\"))"]
      (assert (= "#if DEBUG\n" (emit source)))
      (assert (= 'pp/include (ffirst (read-forms source :c)))))
    (assert (= "#if A\n#elif B\n#else\n#endif\n"
               (emit "##(if A) ##(elif B) ##(else) ##(endif)")))
    (assert (str/includes? (emit "(defclass X ##(if A)
                                   (Run: void [] ##(if DEBUG) (Log) ##(endif))
                                   ##(endif))")
                           "#if A\n  void Run() {\n    #if DEBUG\n    Log();\n    #endif\n  }\n  #endif"))
    (doseq [bad ["#(if DEBUG)" "#(endif)" "(cs/directive if DEBUG)"
                 "##(if)" "##(elif A B)" "##(else A)" "##(endif A)" "##(include \"a.h\")"]]
      (assert (fails? #(emit bad)) bad))
    (assert (str/includes? (emit "(defclass X (F: void [] (decl [n: int | const = 3])))")
                           "const int n = 3;"))
    (assert (= (emit "(defclass X (F: void [] (dotimes [y: long, rows x data.Length] (Visit x y))))")
               (emit "(defclass X (F: void []
                        (cs/for [(decl [y: long = 0]) (clo/infix \"<\" y rows) (__++ y)]
                          (cs/for [(decl [x: int = 0]) (clo/infix \"<\" x data.Length) (__++ x)]
                            (Visit x y)))))")))
    (assert (= (emit "(defclass X | #[A] [])") (emit mixed)))
    (assert (= '((objc/send obj :draw)) (read-forms mixed :m)))
    (assert (= "a[:, 1:4]\n" (compiler/compile-source (compiler/dialect :py) mixed)))
    (let [code (emit "(defclass Hooks | abstract partial
                        (decl Run: void | public abstract [])
                        (decl Read: int | static extern [])
                        (decl BeforeFaces: void | partial [])
                        (BeforeFaces: void | partial []))")]
      (assert (str/includes? code "public abstract void Run();"))
      (assert (str/includes? code "static extern int Read();"))
      (assert (str/includes? code "partial void BeforeFaces();\n  partial void BeforeFaces() {\n  }")))
    (doseq [bad ["(defclass X (decl F: void | extern [] (Run)))"
                 "(defclass X | abstract (decl F: void | abstract [] (Run)))"
                 "(defclass X (decl F: void | partial [] (Run)))"
                 "(defclass X (decl F: void))"
                 "#[]" "#[In]" "#[A] 1"
                 "(defclass X [x: (out int)])"
                 "(defclass X (F: void [x: (ref (out int))]))"
                 "(defclass X (F: void [:out x: int]))"
                 "(defclass X (F: void [] (dotimes (decl [i: int]) (Visit i))))"
                 "(defclass X (F: void [] (yield :break 1)))"]]
      (assert (fails? #(emit bad)) bad))))

(defn html-tests []
  (let [compile-as #(compiler/compile-source (compiler/dialect %1) %2)
        emit #(compile-as :html %)
        css "[.note {:color \"red\"} [&:hover {:color \"blue\"}]]"
        js "(decl [xs | let = [1, , 3]]) (decl [options | let = {xs :label \"go\"}])"
        page (str "[style " css "] [script {:type \"module\"} " js "] [p {:id \"x\"} 42]")]
    (assert (= (str "<style>\n" (compile-as :css css) "</style>\n"
                    "<script type=\"module\">\n" (compile-as :js js) "</script>\n"
                    "<p id=\"x\">42</p>\n")
               (emit page)))
    (let [branches (str "#?@(:html [" page "] :js [(log)])")]
      (assert (= (emit page) (emit branches)))
      (assert (= '[(log)] (read-forms branches :js))))
    (assert (= "<style>\np {\n  color: red;\n}\n</style>\n<script>\nlog(2);\n</script>\n"
               (emit "[style #?(:css [p {:color \"red\"}])] [script #?(:js (log 2))]")))
    (assert (= "<img alt=\"&quot;&amp;&lt;\" width=\"10\">\n"
               (emit "[img {:alt \"\\\"&<\" :width 10}]")))
    (assert (= "<script src=\"x.js\" defer></script>\n"
               (emit "[script {:src \"x.js\" :defer true}]")))
    (assert (= "<style>\n.note {}\n</style>\n<div class=\"note\"></div>\n"
               (emit "[style [.note]] [.note]")))
    (let [source "#?(:html [main#app>script.boot (decl [xs | let = [1, , 3]])] :js [(log)])"]
      (assert (= "<main id=\"app\"><script class=\"boot\">\nlet xs = [1, , 3];\n</script></main>\n"
                 (emit source)))
      (assert (= (read-forms "[(log)]" :js) (read-forms source :js))))
    (doseq [kind [:js :plist :c]]
      (assert (fails? #(read-forms "[div#app]" kind)) kind))
    (assert (= "<section><style id=\"theme\">\n.note {}\n</style></section>\n"
               (emit "[section>style#theme [.note]]")))
    (assert (= "<div class=\"big box\" id=\"main\">&lt;b&gt;<b>x</b>true42</div>\n"
               (emit "[.box#main {\"class\" \"big\"} [:fragment \"<b>\" [:raw-html \"<b>x</b>\"] true nil 42]]")))
    (assert (= "<p style=\"content: &quot;A &amp; B&quot;; padding: 0;\">ok</p>\n"
               (emit "[p {:style {:content \"\\\"A & B\\\"\" :padding 0}} \"ok\"]")))
    (assert (= "<img alt=\"\" title=\"a &amp; b\">\n"
               (emit "[img {:style {} :class [] :id nil :alt \"\" :title [\"a\" \"&\" \"b\"]}]")))
    (doseq [bad ["[a#one#two]" "[div..x]" "[a>>b]" "[div>]" "[br>span]"
                 "[style>p]" "[title>b]" "[:raw-html [b]]" "[:raw-html \"a\" \"b\"]"
                 "[:fragment {:id \"x\"}]" "[p {:style [a]}]" "[p {:style {:x (f)}}]"
                 "[p {:class [[1]]}]" "[p {:style {:color \"red\" :color \"blue\"}}]"]]
      (assert (fails? #(emit bad)) bad))
    (assert (= "<fragment>&lt;b&gt;</fragment><raw-html>&amp;</raw-html>\n"
               (emit "[:fragment [fragment \"<b>\"] [:fragment] [raw-html \"&\"]]")))
    (doseq [bad ["[<>]" "[:hiccup/raw-html \"x\"]" "[:raw-html]" "[:<>]" "[:!DOCTYPE html]" "[:button]" "[p :word]" "[a {:title :name}]" "[p {:style {:color :red}}]"
                 "[!DOCTYPE xml]" "[p] [!DOCTYPE html]" "[p [!DOCTYPE html]]"
                 "[input \"oops\"]" "[title [b]]" "[p {:id 1 \"ID\" 2}]" "[p (log)]"
                 "[script {:type \"application/json\"} (log)]" "[script \"a\" (log)]"
                 "[style \"</st\" \"yle>\"]" "[script (log \"</ScRiPt >\")]"
                 "[script \"<!--\"]" "[script (log)] [div {a}]"]]
      (assert (fails? #(emit bad)) bad))))

(defn css-at-rule-tests []
  (let [emit #(compiler/compile-source (compiler/dialect :css) %)
        query "[@media screen (or (color) (>= width \"40rem\")) [a {:margin 0}]]"
        branches (str "#?(:css " query " :html [style " query "] :js (log))")]
    (assert (= "@media screen and ((color) or (width >= 40rem)) {\n  a {\n    margin: 0;\n  }\n}\n"
               (emit branches) (emit query)))
    (assert (= (str "<style>\n" (emit query) "</style>\n")
               (compiler/compile-source (compiler/dialect :html) branches)))
    (assert (= '[(log)] (read-forms branches :js)))
    (doseq [source ["@media" "(display: \"grid\")"]]
      (assert (fails? #(read-forms source :js))))
    (doseq [[source css]
            [["[@supports (border: \"1px solid red\")]" "@supports (border: 1px solid red) {}"]
             ["[@supports (selector &:hover)]" "@supports selector(&:hover) {}"]
             ["[@supports (not (or (display: \"grid\") (display: \"flex\")))]"
              "@supports not ((display: grid) or (display: flex)) {}"]
             ["[@media (and (color) (or (hover) (pointer: \"fine\")))]"
              "@media (color) and ((hover) or (pointer: fine)) {}"]
             ["[@media (= color 8), (< 3 color), (> width \"1em\")]"
              "@media (color = 8), (3 < color), (width > 1em) {}"]
             ["[@media (min-width: \"40rem\")]" "@media (min-width: 40rem) {}"]
             ["[@media \"only screen and (color)\"]" "@media only screen and (color) {}"]
             ["[@container sidebar (> width \"30em\")]" "@container sidebar (width > 30em) {}"]
             ["[@keyframes fade [from {:opacity 0}] [to {:opacity 1}]]"
              "@keyframes fade {\n  from {\n    opacity: 0;\n  }\n  to {\n    opacity: 1;\n  }\n}"]
             ["[@layer theme (@layer base, accents)]" "@layer theme {\n  @layer base, accents;\n}"]
             ["(@custom-rule test)" "@custom-rule test;"]
             ["[@custom-rule test]" "@custom-rule test {}"]]]
      (assert (= (str css "\n") (emit source)) source))
    (doseq [bad ["[@media ()]" "[@media (and (color))]" "[@media (not (color) (hover))]"
                 "[@media (> width)]" "[@media (<= width 1 2)]" "[@media (= 0 width 1)]"
                 "[@media (color) (hover)]" "[@supports (display \"grid\")]"
                 "[@supports (display:)]" "[@supports (display: grid)]"
                 "[@supports (display: \"grid\" gap: \"1rem\")]" "[@supports (selector)]"
                 "[@supports (selector p, a)]" "(@layer ,a)" "(@layer a,,b)" "(@layer a,)"
                 "(@media (color) [p])" "(@font-face {:src \"url(a)\"})"]]
      (assert (fails? #(emit bad)) bad))))

(defn css-tests []
  (let [emit #(compiler/compile-source (compiler/dialect :css) %)
        source "#?(:css [.alert + .alert {:margin-top \"1rem\"}] :js (decl [x | let = 1]))"]
    (assert (= ".alert + .alert {\n  margin-top: 1rem;\n}\n" (emit source)))
    (assert (= (read-forms "(decl [x | let = 1])" :js) (read-forms source :js)))
    (assert (fails? #(read-forms "[&:(not :disabled)]" :js)))
    (doseq [[source expected]
            [["button:(not :disabled)" "button:not(:disabled)"]
             ["button :(not :disabled)" "button :not(:disabled)"]
             ["button\n  :(not :disabled)" "button :not(:disabled)"]
             ["button:(not :disabled):hover" "button:not(:disabled):hover"]
             ["button:(not :disabled) :hover" "button:not(:disabled) :hover"]
             ["&:(is :hover,:focus)::before" "&:is(:hover, :focus)::before"]
             ["&:(is h1 h2, section p)" "&:is(h1 h2, section p)"]
             ["&:(not :(where .a, .b))" "&:not(:where(.a, .b))"]
             ["&:(has > img) + &" "&:has(> img) + &"]
             ["p:(nth-child \"2n+1\")" "p:nth-child(2n+1)"]
             ["a ~ b, #nav > a, .dark &" "a ~ b, #nav > a, .dark &"]
             ["\"input[type=text]\":(not :disabled)" "input[type=text]:not(:disabled)"]
             [":root, ::before, &:hover, &::after" ":root, ::before, &:hover, &::after"]]]
      (assert (= (str expected " {}\n") (emit (str "[" source " {}]"))) source))
    (let [rule "[button:(is :hover, :focus), a :hover {:opacity 0.5, :color \"blue\"}]"
          branches (str "#?(:css " rule " :html [style " rule "] :js (log))")]
      (assert (= (emit rule) (emit branches)))
      (assert (= (str "<style>\n" (emit rule) "</style>\n")
                 (compiler/compile-source (compiler/dialect :html) branches)))
      (assert (= '[(log)] (read-forms branches :js))))
    (doseq [bad ["[a,,b]" "[,a]" "[a, {}]" "[a:(is ,b)]" "[a:(not)]" "[a:(is b,)]"
                 "[a : (not b)]" "[a: (not b)]" "[a:(is (f))]" "[a {:color :red}]"
                 "[a {:color red}]" "[a {color \"red\"}]"]]
      (assert (fails? #(emit bad)) bad))
    (assert (= "@page {\n  /* page */\n  @top-right {}\n  margin: 0;\n}\n"
               (emit "[\"@page\" {} \"/* page */\" [\"@top-right\"] {:margin 0}]")))
    (doseq [bad ["[]" "[{}]" "{:color \"red\"}" "(when x [a])" "[a 1]"
                 "[a {:color nil}]" "[a {1 :red}]" "[a {:color (f)}]"
                 "[a {:color \"red\" :color \"blue\"}]"]]
      (assert (fails? #(emit bad)) bad))))

(defn check! [dir]
  (operator-declaration-tests dir)
  (mutation-operator-tests dir)
  (mutation-substitution-tests)
  (operator-substitution-tests)
  (infix-form-tests)
  (native-operator-tests)
  (native-attribute-tests)
  (spec-tests dir)
  (post-test-loop-tests)
  (iteration-tests)
  (annotation-modifier-tests)
  (function-modifier-tests)
  (method-call-tests)
  (css-tests)
  (css-at-rule-tests)
  (html-tests)
  (plist-tests)
  (csharp-tests)
  (optional-access-tests dir)
  (csharp-query-tests dir)
  (java-tests/check! dir)
  (string-tests)
  (kotlin-tests dir)
  (fragment-tests)
  (sibling-spacing-tests)
  (host-tests-fragments dir)
  (swift/check! dir)
  (scripts/check! dir)
  (alias-tests)
  (conversion-tests dir)
  (assignment-tests dir)
  (generic-tests)
  (declaration-comma-tests)
  (grouped-name-tests)
  (specifier-tests)
  (decl-tests)
  (member-access-tests)
  (type-boundary-tests)
  (substitution-tests)
  (dialect-tests)
  (independent-output-tests)
  (shader-composition-tests)
  (shader-target-tests)
  (cond-tests)
  (project-tests dir)
  (host-tests (str dir))
  (reader-tests)
  (native-attribute-tests)
  (comment-tests)
  (float-tests)
  (dependency-tests)
  (literal-binding-tests)
  (negative-tests)
  (member-tests (str dir))
  (native-call-tests (str dir))
  (native-block-tests (str dir))
  (file-format-tests dir)
  (module-tests (str dir)))

(defn main []
  (fs/with-temp-dir [dir {}] (check! dir)))
