(ns clo.checks.java
  (:require [babashka.fs :as fs]
            [babashka.process :as p]
            [clojure.string :as str]
            [clo.compile :as compiler]
            [clo.reader :as reader]
            [clo.spec :as spec]))

(def callbacks
  "(package example)
   (import :static java.lang.Math.abs)
   (defclass Base | abstract
     [offset: int | protected final]
     (Base [n: int] (set! offset n))
     (decl next: int | abstract [n: int]))
   (defclass Callbacks | public final :extends Base
     (Callbacks | private [] (super 1))
     (next: int | @Override @(SuppressWarnings \"unused\") [n: int | final] (return (clo/infix \"+\" offset (abs n))))
     (main: void | public static [args: [String]]
       (decl [n: int = 1])
       (when (clo/prefix \"!\" (call (str (java/inc n) (java/inc n) \":\" n) .equals \"12:3\"))
         (throw (new AssertionError)))
       (decl [values: [int] = (java/array int 2)])
       (decl [base: Base =
         (new-proxy Base [(clo/infix \"+\" 1 2)]
           [step: int | private final = 2]
           (next: int | @Override public [n: int] (return (clo/infix \"+\" offset step n))))])
       (when (clo/infix \"!=\" (base.next 4) 9) (throw (new AssertionError)))
       (decl [listener: Runnable =
         (new-proxy Runnable []
           (run: void | @Override public []
             (synchronized values
               (dotimes [i values.length]
                 (set! values i (call (new Callbacks) .next i))))))])
       (listener.run)
       (decl [table: [[int]] = (java/array [int] 1)])
       (set! table 0 values)
       (when (clo/infix \"!=\" (get-in table [0 1]) 2) (throw (new AssertionError)))
       (decl [bits: long = 0x80L])
       (do (>>= bits 1) :while (clo/infix \">\" bits 1))
       (try
         (case (get values 1)
           2, 3 (do (+= bits 1) (break))
           (throw (new AssertionError)))
         (catch RuntimeException e (throw (new AssertionError e)))
         (finally (+= bits 1)))
       (when (clo/infix \"!=\" bits 3) (throw (new AssertionError)))))")

(defn check! [dir]
  (let [java (compiler/dialect :java)
        swift (compiler/load-language "swift")
        dialects (assoc compiler/dialects :swift swift)
        emit #(compiler/compile-source java %)
        source "#?@(:java [(defclass A | @Deprecated)] :swift [(defclass B | @MainActor [])])"
        forms #(reader/read-forms dialects source %)
        code (emit callbacks)]
    (assert (= 1 (count (forms :java))))
    (doseq [empty-clause ["nil" "null"]]
      (let [header (str/join " " (repeat 3 empty-clause))]
        (assert (str/includes? (emit (str "(defclass X (run: void [] (java/for [" header "] (break))))"))
                               "for (; ; )"))))
    (assert (= (emit "(defclass X (f: void [] (case n [1 2] (break))))")
               (emit "#?(:java (defclass X (f: void [] (case n 1, 2 (break)))) :js (decl [a | let = [1,,2]]))")))
    (assert (= "@Deprecated class A {}\n" (compiler/compile-forms java (forms :java))))
    (assert (= "@MainActor class B {}\n" (compiler/compile-forms swift (forms :swift))))
    (assert (str/includes? code "@Override @SuppressWarnings(\"unused\") int next(final int n)"))
    (assert (str/includes?
              (emit "(defclass Data [items: <Map String <List [byte]>> | @Deprecated private volatile]
                       (accept: void [t: <Class ?> | @Deprecated]))")
              "@Deprecated private volatile Map<String, List<byte[]>> items;\n  void accept(@Deprecated Class<?> t)"))
    (assert (str/includes? (emit "(defclass X
                                     ;; callback
                                     (run: void | @Override [] (send (char \"/\") 10_000 0.35f)))")
                           "class X {\n  @Override void run() {\n    send('/', 10_000, 0.35f);"))
    (assert (= "interface Hooks {\n  void run();\n  default void reset() {}\n  static void init() {}\n  private void log() {}\n}\n"
               (emit "(definterface Hooks
                        (run: void [])
                        (reset: void | default [])
                        (init: void | static [])
                        (log: void | private []))")))
    (assert (= "abstract class Hook {\n  public abstract void run();\n  static native int read();\n  void reset() {}\n}\n"
               (emit "(defclass Hook | abstract
                        (decl run: void | public abstract [])
                        (decl read: int | static native [])
                        (reset: void []))")))
    (assert (= "class X {\n  Object a = new Box();\n  Object b = new Box<>(1);\n  Object c = new Box<String>();\n}\n"
               (emit "(defclass X [a: Object = (new Box),
                                   b: Object = #?(:java (new <Box> 1) :swift nil),
                                   c: Object = (new <Box String>)])")))
    (assert (str/includes? (emit "(defclass X [x: Object = #?(:java (new-proxy <Box> [1 2]))])")
                           "new Box<>(1, 2) {}"))
    (doseq [bad ["(defclass X [x: Object = (new Foo :body)])"
                 "(defclass X [x: Object = (new-proxy Foo)])"
                 "(defclass X [x: Object = (new-proxy Foo 1)])"
                 "(defclass X [x: <Box>])" "(defclass X [x: <List <Box>>])"
                 "(defclass X [x: Object = (new Box :<>)])"
                 "(definterface X (run: void [] (work)))"
                 "(definterface X (decl run: void [] (work)))"
                 "(defclass X (decl read: int | native [] (return 0)))"
                 "(defclass X | abstract (decl run: void | abstract [] (work)))"
                 "(defclass X (decl read: int | native))"
                 "@() (defclass X)" "(defclass X [n: float = 1_f])"
                 "@Override" "@Override 2" "#[Override] (defclass X)" "(defclass X @Deprecated)"
                 "(defclass X [n: int | public private])" "(defclass X [a b: int = 1])"
                 "(defclass X [a: int =])" "(defclass X [a: int :init 1])"
                 "(defclass X (Y []))" "(defclass X (decl f: void [] (run)))"
                 "(definterface X :implements [Y])" "(defclass X (f: void [a: int | static]))"
                 "(defclass X (f: void [] (try (run))))" "(defclass X (f: void [] (var n)))"
                 "(defclass X (f: void [] (java/for [i] (run))))"
                 "(defclass X (f: void [] (cs/inc i)))"
                 "#?(:java #[Override] :cs (defclass X))" "#?(:java (defclass X) :c @A x)"]]
      (assert (try (emit bad) false (catch clojure.lang.ExceptionInfo _ true)) bad))
    (let [out (fs/file dir "java")
          meter (fs/file out "Meter.java")
          listener (fs/file out "Callbacks.java")
          options {:shutdown p/destroy :out :string}]
      (compiler/compile! (fs/file spec/root "test/Meter.java.clo") out #{})
      (spit listener code)
      (p/shell options "javac" "-Xlint:all" "-Werror" "-d" (str out) (str meter) (str listener))
      (assert (= "4\n8\n10\n" (:out (p/shell options "java" "-cp" (str out) "example.Meter"))))
      (p/shell options "java" "-cp" (str out) "example.Callbacks"))))
