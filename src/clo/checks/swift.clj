(ns clo.checks.swift
  (:require [babashka.fs :as fs]
            [babashka.process :as p]
            [clojure.string :as str]
            [clo.compile :as compiler]
            [clo.reader :as reader]
            [clo.spec :as spec]))

;; The timing functions from Sqwift's examples/prayer.swift.
(def breathing
  "(import Foundation)
   (decl [inhale: TimeInterval | let = 4])
   (decl [hold: TimeInterval | let = 1])
   (decl [exhale: TimeInterval | let = 6])
   (decl [rest: TimeInterval | let = 1])
   (decl [breath | let = (clo/infix \"+\" inhale hold exhale rest)])
   (defn inCurve: Double [_ x: Double]
     (clo/infix \"/\" (clo/infix \"-\" 1 (cos (clo/infix \"*\" x .pi))) 2))
   (defn outCurve: Double [_ x: Double]
     (decl [k | let = 3.0])
     (clo/infix \"/\" (clo/infix \"-\" 1 (exp (clo/infix \"*\" (clo/prefix \"-\" k) x))) (clo/infix \"-\" 1 (exp (clo/prefix \"-\" k)))))
   (defn lungs: Double [:at time: TimeInterval]
     (decl [t | let = (clo/infix \"-\" time (clo/infix \"*\" breath (floor (clo/infix \"/\" time breath))))])
     (when (clo/infix \"<\" t inhale) (return (inCurve (clo/infix \"/\" t inhale))))
     (when (clo/infix \"<\" t (clo/infix \"+\" inhale hold)) (return 1))
     (when (clo/infix \"<\" t (clo/infix \"+\" inhale hold exhale)) (return (clo/infix \"-\" 1 (outCurve (clo/infix \"/\" (clo/infix \"-\" t inhale hold) exhale)))))
     0)")

(def values
  "(deftypealias Words (:first String, :last String))
   (defn countSteps: Int []
     (decl [n: Int | var = 0])
     (repeat (set! n (clo/infix \"+\" n 1)) :while (clo/infix \"<\" n 3))
     n)
   (decl [names: [Words] | let = ['(\"one\" \"two\") (:first \"three\", :last \"four\")]])
   (defn greeting: String | @discardableResult [_ key: String]
     (decl [table: {String Words} | let = {\"pair\" (get names 0)}])
     (decl [(a, b) | let = (get-in table [key ! .self])])
     (clo/infix \"+\" a b))
   (defn optional: Int [_ maybe: \"(Int, Int)?\"]
     (if [:decl [(tuple a b) | let = maybe]] (clo/infix \"+\" a b) 0))
   (defn length: Int [_ text: String?]
     (decl [upper | let = (call text ?.uppercased)])
     (?? (get upper ?.count) 0))
   (defn mutate [_ x: (inout Int)] (set! x (clo/infix \"+\" x 1)))
   (defn register [_ handler: @escaping @Sendable (fn: Void [(inout Int) :async :throws])])
   (defn change: Int []
     (decl [start | let = 1])
     (decl [x | var = start])
     (decl [y: Int | var = 2])
     (set! x (clo/infix \"+\" x y))
     (set! y 4)
     (clo/infix \"+\" x y))")

(def declarations
  "(defprotocol Named
     (swift/prop name: String :get)
     (describe: String []))
   (defclass Base []
     (describe: String [] \"base\"))
   (defclass Child: Base Named [name: String | let]
     (init [name: String] (set! self.name name))
     (describe: String | override [] self.name))
   (extension Cross (doubledWidth: CGFloat [] (clo/infix \"*\" width 2)))
   (defenum Reply [:case empty, :case missing, :case (message. :code Int :text String)])
   (decl [reply: Reply | let = (message. :code 200 :text \"OK\")])
   (defenum Line: String CaseIterable [:case off = \"Off\", :case text = \"Text\"])
   (defn answer: Int [] 42)
   (defn answer: String [_ text: String] text)
   (decl [numbers | let = [1 2 3]])
   (decl [twice | let = (numbers.map #(clo/infix \"*\" % 2))])
   (decl [sorted | let = (numbers.sorted :by #(clo/infix \">\" %1 %2))])
   (decl [addOne | let = (fn: Int [x: Int] (clo/infix \"+\" x 1))])
   (decl [upper | let = (call [\"a\" \"b\"] .map (fn [s] (s.uppercased)))])")

(def queries
  "(defn extract: String [_ item: Any]
     (when [:case [text: String | let = item] :when (clo/prefix \"!\" text.isEmpty)] (return text))
     \"missing\")
   (defn parse: Int [_ maybe: String?]
     (guard :decl [maybe | let, n | let = (Int maybe)] :when (clo/infix \">\" n 0) :else (return 0))
     n)
   (defn countOK: Int [_ replies: [Reply]]
     (decl [total | var = 0])
     (doseq [:case [(message. :code c :text text) | let] replies :when (clo/infix \"==\" c 200)]
       (set! total (clo/infix \"+\" total text.count)))
     total)
   (defn code: Int [_ r: Reply]
     (match r [(message. c _) | let] (return c) .empty, .missing (return 0)))
   (defn classify: String [_ n: Int]
     (case n 0 (return \"zero\") 1, 2 (return \"small\") (return \"other\")))
   (defn countdown: Int [_ n: Int]
     (decl [remaining | var = n])
     (while [(clo/infix \">\" remaining 0) :when true] (set! remaining (clo/infix \"-\" remaining 1)))
     remaining)
   (defn invoke: Int [_ key: String]
     (decl [handlers: \"[String: (Int) -> Int]\" | let = {\"increment\" addOne}])
     (?? (call-in handlers [key ?] 4) -1))
   (defn firstValue: Int [_ values: [Int]]
     (cond [:decl [x | let = values.first] :when (clo/infix \">\" x 1)] (return x)
           values.isEmpty (return 0)
           :else (return 1)))
   (defn mutableOptional: Int [_ maybe: Int?]
     (guard :decl [x | var = maybe] :else (return 0))
     (+= x 1)
     x)
   (defn mutablePattern: Int [_ r: Reply]
     (match r [(message. c _) | var] (do (+= c 1) (return c)) (return 0)))
   (defn mutableLoop: Int [_ replies: [Reply]]
     (decl [total | var = 0])
     (doseq [:case [(message. c _) | var] replies]
       (+= c 1)
       (+= total c))
     total)")

(defn compile-and-run! [dir id code]
  (let [source (fs/file dir (str id ".swift"))
        exe (fs/file dir id)]
    (spit source code)
    (p/shell {:shutdown p/destroy} "swiftc" "-warnings-as-errors" "-module-cache-path"
             (str (fs/path dir "cache")) (str source) "-o" (str exe))
    (p/shell {:shutdown p/destroy} (str exe))))

(defn module-code [source]
  (:code (first (compiler/compile-module (compiler/read-module source) "example.swift.clo" {}))))

(defn check! [dir]
  (let [path (compiler/language-file "swift.md")
        swift (compiler/load-language "swift")
        cross (some (fn [{:keys [role text]}]
                      (when (and (= role "input") (re-find #"\(defstruct Cross[: ]" text)) text))
                    (spec/blocks path))]
    (assert cross)
    (let [emit #(compiler/compile-source swift %)
          source "(defn ready: Bool | @(available iOS 17.0 *) @discardableResult [] true)"
          [form] (reader/read-forms {:swift swift} source :swift)]
      (assert (= 'defn (first form)))
      (assert (= 2 (count (filter reader/modifier-annotation? form))))
      (assert (str/starts-with? (emit source) "@available(iOS 17.0, *) @discardableResult func ready() -> Bool"))
      (assert (try (emit "(defn ^{:objc true} ready: Bool [] true)") false
                   (catch clojure.lang.ExceptionInfo _ true)))
      (assert (str/starts-with? (emit "(defn ready: Bool | @objc [] true)") "@objc func ready"))
      (doseq [[type value] [["Bool" "true"] ["Bool" "false"] ["String?" "nil"]]]
        (let [code (emit (str "(defclass A [] (swift/prop value: " type " | override " value "))"))]
          (assert (str/includes? code (str "override var value: " type " {\n    return " value)))))
      (assert (= "let xs = (true, false, nil)\n" (emit "(decl [xs | let = (quote (true false nil))])")))
      (assert (str/includes? (emit "(defclass X [] (run | @MainActor final public async throws []))")
                             "@MainActor final public func run() async throws {}"))
      (assert (str/includes? (emit "(defprotocol P (init | async throws []) (run | async throws []))")
                             "init() async throws\n  func run() async throws\n"))
      (assert (str/starts-with? (emit "(defn f | (nonisolated unsafe) [])")
                                "nonisolated(unsafe) func f()"))
      (assert (str/includes? (emit "(defprotocol P (run | rethrows [f: (fn: Void [:throws])]))")
                             "func run(f: () throws -> Void) rethrows"))
      (assert (str/includes? (emit "(defclass View [] (draw | @objc override [_ r: NSRect]))")
                             "@objc override func draw(_ r: NSRect)"))
      (assert (str/includes? (emit "(defn f [_ cb: @(convention c) (fn: Void [Int32])])")
                             "@convention(c) (Int32) -> Void"))
      (assert (str/includes? (emit "(defstruct X [n: Int | @State private var = 0])")
                             "@State private var n: Int = 0"))
      (assert (= "struct Settings {\n  static let n: Int = limit\n  var enabled: Bool = false\n}\n"
                 (emit "(defstruct Settings [n: Int | static let = limit, enabled: Bool | var = false])")))
      (assert (= "let f = { () -> Bool in return (1 == 1) }\n"
                 (emit "(decl [f | let = (fn: Bool [] (clo/infix \"==\" 1 1))])")))
      (assert (= (emit "(decl [f | let = (fn [] 1)])") (emit "(decl [f | let = (fnc [] [] 1)])")))
      (assert (= "let f = { [unowned target = self.delegate, scale] in target.update(scale) }\n"
                 (emit "(decl [f | let = (fnc [target | unowned = self.delegate, scale] [] (target.update scale))])")))
      (assert (= "let notify = { [unowned self, title] in self.update(title) }\n"
                 (emit "(decl [notify | let = (fnc [self | unowned, title] [] (self.update title))])")))
      (assert (= "let add = { [bias] (n: Int) -> Int in return (n + bias) }\n"
                 (emit "(decl [add | let = (fnc: Int [bias] [n: Int] (clo/infix \"+\" n bias))])")))
      (assert (str/includes? (emit "(defn f [:var x: (inout Int)])") "func f(var x: inout Int)"))
      (assert (= "let point = (x: f(a, b), y: g())\n"
                 (emit "(decl [point | let = (:x (f a, b), :y (g))])")))
      (assert (= "switch r {\ncase .a(let x), .b(let x): print(x)\ndefault: break\n}\n"
                 (emit "#?(:swift (match r [(a. x) | let], [(b. x) | let] (print x) (break)) :py (f, x))")))
      (assert (= "if case is String = item {\n  print(item)\n}\n"
                 (emit "(when [:case [: String = item]] (print item))")))
      (assert (= "guard let x = value, var y else {\n  return\n}\n"
                 (emit "#?(:swift (guard :decl [x | let = value, y | var] :else (return))
                           :kt (missing form))")))
      (assert (str/includes? (emit "(defstruct X [a: [Int] | let] (swift/prop x: Int (get (get a 0))))")
                             "return a[0]"))
      (doseq [level ["private" "fileprivate" "internal" "package" "public"]]
        (let [declaration (str "(defclass X [n: Int | (" level " set) var])")]
          (assert (str/includes? (emit declaration) (str level "(set) var n: Int")))
          (assert (= (emit declaration) (emit (str/replace declaration ":(" ": ("))))))
      (assert (str/includes? (emit "(defclass X [n: Int | @State (private set) var = 0])")
                             "@State private(set) var n: Int = 0"))
      (assert (str/includes? (emit "(defclass X [owner: X | (unowned unsafe) let])")
                             "unowned(unsafe) let owner: X"))
      (assert (str/includes? (emit "(defclass X [n: Int | (nonisolated unsafe) var])")
                             "nonisolated(unsafe) var n: Int"))
      (assert (str/includes? (emit "(defclass X [handler:(fn: Void [Int]) | let, point: (Int, Int) | let])")
                             "let handler: (Int) -> Void\n  let point: (Int, Int)"))
      (assert (= "let result = draw((x, y), color)\n"
                 (emit "(decl [result | let = (draw (x, y), color)])")))
      (assert (= "typealias Pair = (Int, (x: Int, y: Int))\n"
                 (emit "(deftypealias Pair (Int, (:x Int, :y Int)))")
                 (emit "(deftypealias Pair (tuple Int (tuple :x Int :y Int)))"))))
    (let [languages (assoc compiler/dialects :swift swift)
          read-as #(reader/read-forms languages %1 %2)
          tuples "#?(:py (f, x) :swift (f, x) :js (f, x))"
          source "#?(:c ##(when (defined FLAG) (draw)) :swift ##(when DEBUG (run #(clo/infix \"+\" % 1))))"]
      (let [choice "#?(:swift (defclass X [n: Int | (private set) var]) :py (decl [x | let = (get a #[:(inc i)])]))"]
        (assert (= (read-as choice :py) (read-as "(decl [x | let = (get a #[:(inc i)])])" :py)))
        (assert (str/includes? (compiler/compile-source swift choice) "private(set) var n: Int")))
      (doseq [kind [:py :swift]]
        (assert (= '[(tuple f x)] (read-as tuples kind)) kind))
      (assert (= '[(f x)] (read-as tuples :js)))
      (assert (= 'pp/when (ffirst (read-as source :c))))
      (assert (= "let label = \"\\(now()) \\(String(\"\\(n)\"))\"\n"
                 (compiler/compile-source swift "(decl [label | let = (str (now) \" \" (String (str n)))])")))
      (assert (= "let x = (a !== b)\n"
                 (compiler/compile-source swift "(decl [x | let = #?(:swift (clo/infix \"!==\" a b) :c (clo/infix \"!=\" a b))])")))
      (assert (= 'swift/short (-> (read-as source :swift) first last last first)))
      (assert (= (compiler/compile-source swift "(decl [text | let = (str \"x \" n)])")
                 (compiler/compile-source swift "#?(:swift (decl [text | let = (str \"x \" n)]) :c (print 1))")))
      (doseq [source ["#?(:swift (print 1) :c \"\\(x)\")" "#?(:swift (print 1) :c #(draw))"
                      "#?(:c (draw) :swift ##(include \"a.h\"))" "#?(:swift (print 1) :c :=)"]]
        (assert (try (read-as source :swift) false (catch clojure.lang.ExceptionInfo _ true)) source)))
    (doseq [invalid ["(defn f [x: Int =])" "(defn f [x y: Int = 1])"
                     "(defclass X [x: Int])" "(defclass X [x: Int | let, y: Int])"
                     "(guard :let x :else (return))" "(when [:var [x value]] (print x))"
                     "(guard :decl x :else (return))" "(guard :decl [] :else (return))"
                     "(guard :decl [x = value] :else (return))"
                     "(guard :decl [x | let = value, y = other] :else (return))"
                     "(guard :decl [x | let var = value] :else (return))"
                     "(guard :decl [x | private let = value] :else (return))"
                     "(when [:case [x | let]] (print x))"
                     "(when [:case [x = value]] (print x))"
                     "(when [:case [(some. x) | let = value, y | let = other]] (print x))"
                     "(match value [(some. x)] (print x))"
                     "(match value [(some. x) | let = other] (print x))"
                     "(doseq [:case [(some. x) | let = other] values] (print x))"
                     "(decl [p | let = (1,)])" "(decl [p | let = (:x 1,)])" "(decl [p | let = (x,, y)])"
                     "(case n 1, 2)" "(match n .a,, .b (run))"
                     "(defstruct X [n: Int 1])" "(defstruct X [n: Int =])"
                     "(defstruct X [x y: Int = 1])" "(defenum X: Int [:case a 1])"
                     "(defenum X: Int [:case a =])" "(defn f [x :- Int := 2 :-> Int] x)"
                     "(defn f [x: Int -> Bool] true)" "(defn f [] ->)"
                     "(decl [f | let = (fn [-> Bool] true)])" "(decl [f | let = (fn: Bool [])])"
                     "(deftypealias Bad (fn [Int -> Bool]))" "(deftypealias Bad (fn [Int] -> Bool))"
                     "(decl [f | let = (fn [x: Int] -> Bool true)])" "(decl [f | let = (fn :block [] true)])"
                     "(defprotocol P (f: Bool [] true))" "(defprotocol P (f [] -> Bool))"
                     "(defn f [] -> Bool true)" "(defclass X [] (f [] -> Bool true))"
                     "(defn f ([] 0) ([x: Int] x))" "(defn f ([] -> Int 0))"
                     "(decl [f | let = (fn [x: Int = 1] x)])" "(defprotocol P (f [x: Int = 1]))"
                     "(decl [a | let = (.read x)])" "(decl [a | let = (clo/-> x .read)])" "(decl [a | let = (clo/-> x (.take 2))])"
                     "(clo/infix \"===\" a)" "(!== a b c)" "(is x)" "(is x [Int Int])"
                     "\"\\(n)\" \"\\()\"" "\"\\(a\"" "\"\\(a)" "(swift/interpolate x)" "(pp/if X a b)"
                     "##(when DEBUG)" "##(if DEBUG (draw))" "##(when (defined X) (draw))"
                     "##(if DEBUG (do) (draw))" "##(include \"a.h\")"
                     "(defn f [] (let [:var x 1] (print x)))"
                     "(defn f [] (decl [x | var let = 1]))"
                     "(deftypealias Pair (Int Int))" "(defn f [x: (:a Int :b Int)])"
                     "(defn f: [(Int Int)] [] 1)" "@objc" "@(bad)"
                     "(defn f [x: [(inout Int)]])" "(defn f [x: (consuming (borrowing Int))])"
                     "(defn f [x: @autoclosure (fn: Int [Int])])"
                     "(deftypealias Bad @escaping (fn: Int [Int]))"
                     "(defn bad [x: @escaping Int])"
                     "(decl [f | let = (fn [:name x: Int] x)])" "(decl [a | let = (call-in f [?])])"
                     "(decl [f | let = #(clo/infix \"+\" % #(clo/infix \"*\" % 2))])" "(decl [f | let = #(print %&)])"
                     "(decl [f | let = ^{:captures [[:weak self]]} (fn [] (run))])"
                     "(decl [f | let = (fnc [x y] [] x)])"
                     "(decl [f | let = (fnc [x: Int] [] x)])"
                     "(decl [f | let = (fnc [x | strong] [] x)])"
                     "(decl [f | let = (fnc [x | weak unowned] [] x)])"
                     "(decl [f | let = (fnc [=] [] x)])"
                     "(decl [f | let = (fnc [x, x] [] x)])"
                     "(decl [f | let = (fn :captures [[:weak self]] [] (run))])"
                     "(decl [f | let = (fnc self [] (run))])"
                     "(decl [f | let = (fnc [self | weak] (run))])"
                     "(defenum Bad [:case invalid :other x])" "(defclass A [] (init [] -> Int 1))"
                     "(defn f [] (guard [ready] :else (return)))"
                     "(defn f [] (guard :let x))" "(defn f [] (when [:let :when ok] (print)))"
                     "(defn f [] (when [:case ^:var x y] (print)))"
                     "(defn f [] (doseq [:case x xs :when a b] (print)))"
                     "(defn f [] (when [:case p x y] (print)))"
                     "(decl [a | let = '(x 1)])" "(decl [a | let = [1 :label]])" "(decl [a: [A B] | let = []])"
                     "(decl [x | let = (get-in t [key ?])])" "(defn f [] (let [a] (print a)))"
                     "(defstruct X [a :])" "(defstruct X: [])"
                     "(defstruct X [] (swift/prop x: Int))"
                     "(defstruct X [] (swift/prop x: Int (get)))"
                     "(defstruct X [] (swift/prop x: Int (set (print newValue))))"
                     "(defstruct X [] (swift/prop x: Int (get 1) (get 2)))"
                     "(defstruct X [] (swift/prop x: Int (get 1) (didSet (print x))))"
                     "(defstruct X [] (swift/prop x: Int = 0 (get 1)))"
                     "(defstruct X [] (swift/prop x: Int = 0 (didSet [a b] (print a))))"
                     "(defprotocol X (swift/prop x: Int (get 1)))"
                     "(defclass X [:private-set :var n: Int])"
                     "(defclass X [n: Int | (private get) var])"
                     "(defclass X [:(private set extra) | var n: Int])"
                     "(defclass X [n: Int | (public set) (private set) var])"
                     "(defclass X [] (read | (private set) [] 1))"
                     "(defclass X [parent: X? | weak])" "(defclass X [count: Int | (private set) = 0])"
                     "(defn f [x: Int ->] x)" "(defn f [:by x] x)"
                     "(defn f [] (draw :at))" "(defstruct X [^:static x: Int])"]]
      (assert (try (compiler/compile-source swift invalid) false
                   (catch clojure.lang.ExceptionInfo _ true)) invalid))
    (doseq [options ["{:outputs [:java] :swift {:auto-arg-labels? false}}"
                     "{:outputs [:swift] :swift {:auto-arg-labels? _}}"
                     "{:outputs [:swift] :swift {:other _}}"
                     "{:outputs [:swift] :swift _}"]]
      (assert (try (compiler/read-module (str "(ns example " options ") (defclass X [])")) false
                   (catch clojure.lang.ExceptionInfo _ true)) options))
    (doseq [opts ["" " :opts {:swift {:auto-arg-labels? true}}"]]
      (assert (str/includes? (module-code (str "#clo {:langs [:swift]" opts "} (defn f [x: Int])"))
                             "func f(x: Int)")))
    (compile-and-run! dir "labels"
      (module-code
        "#clo {:langs [:swift] :opts {:swift {:auto-arg-labels? false}}}
         (defprotocol Scaler (scale: Int [x: Int, :by factor: Int]))
         (defclass Offset: Scaler [base: Int | let]
           (init [value: Int = 1] (set! self.base value))
           (scale: Int [x: Int, :by factor: Int] (clo/infix \"*\" (clo/infix \"+\" base x) factor)))
         (defn sum: Int [x y: Int, _ z: Int, :extra extra: Int] (clo/infix \"+\" (clo/infix \"+\" x y) (clo/infix \"+\" z extra)))
         (decl [add | let = (fn [x: Int] (sum x 1 2 :extra 3))])
         (decl [offset | let = (Offset 2)])
         (precondition (clo/infix \"==\" (offset.scale (add 1) :by 2) 18))"))
    (compile-and-run! dir "properties"
      (str (compiler/compile-source swift
             "(defprotocol Sized (swift/prop size: Int :get :set))
              (defclass Gauge: Sized
                [parent: Gauge? | weak var,
                 changes: Int | (private set) var = 0,
                 previous: Int | var = 0,
                 pending: Int | var = 0,
                 callback: (fn: Void [Int]) | var = (fn [_] (return))]
                (swift/prop value: Int = 0
                  (willSet [incoming] (set! pending incoming))
                  (didSet
                    (set! previous oldValue)
                    (set! changes (clo/infix \"+\" changes 1))))
                (swift/prop size: Int
                  (get
                    (decl [values | let = [value]])
                    (get values 0))
                  (set [amount]
                    (set! value amount)
                    (callback amount)))
                (swift/prop onChange: (fn: Void [Int]) = (fn [_] (return))
                  (didSet (set! callback onChange))))")
           "let gauge = Gauge()
            var owner: Gauge? = Gauge()
            gauge.parent = owner
            owner = nil
            precondition(gauge.parent == nil)
            var last = 0
            gauge.onChange = { last = $0 }
            gauge.size = 3
            gauge.size = 9
            precondition(gauge.size == 9 && last == 9 && gauge.changes == 2)
            precondition(gauge.previous == 3 && gauge.pending == 9)"))
    (compile-and-run! dir "cross"
          (str (compiler/compile-source swift breathing)
               (compiler/compile-source swift values)
               (compiler/compile-source swift
                 (str cross "\n"
                      "(defstruct Counter [value: Int | var])
                       (defn scaled: CGFloat [_ h: CGFloat, :by factor: CGFloat]
                         (decl [c: Cross | let = (Cross.at :height h)])
                         (c.scaledWidth :by factor))"))
               (compiler/compile-source swift declarations)
               (compiler/compile-source swift queries)
               (compiler/compile-source swift
                 "(defclass Box []
                    (watch: (fn: Bool []) []
                      (fnc [self | weak] [] (clo/infix \"!=\" self nil)))
                    ##(when (clo/prefix \"!\" false)
                        (text: String [:for n: Int = (clo/infix \"+\" 1 2), enabled: Bool = false]
                          ##(if true
                              (str \"n=\" n \", next=\" (clo/infix \"+\" n 1) \", \" enabled \", \" (String \"ok\") \", \\\\(literal)\")
                              \"other\"))))
                  (defn snapshot: (fn: Int []) [_ x: Int]
                    (fnc: Int [saved = (clo/infix \"+\" x 1)] [] saved))
                  (defn checkBox: Bool [_ a: Box, _ b: Box, _ x: Any]
                    (decl [valid | var = false])
                    ##(when (clo/infix \"&&\" true (clo/prefix \"!\" false))
                        (set! valid (clo/infix \"&&\" (clo/infix \"===\" a a) (clo/infix \"!==\" a b) (is x [Int]))))
                    valid)
                  ##(if false
                      (decl [sample | let = 0])
                      (do (decl [sample | let = 1]) (decl [box | let = (Box)])))")
               "precondition(countSteps() == 3)
                precondition(snapshot(6)() == 7)
                var watched: Box? = Box()
                let alive = watched!.watch()
                precondition(alive())
                watched = nil
                precondition(!alive())
                precondition(sample == 1 && checkBox(box, Box(), [1]))
                precondition(box.text() == \"n=3, next=4, false, ok, \\\\(literal)\")
                precondition(box.text(for: 7, enabled: true).hasPrefix(\"n=7, next=8, true\"))
                precondition(length(\"abc\") == 3 && length(nil) == 0)
                precondition(optional((2, 3)) == 5 && optional(nil) == 0)
                precondition(extract(\"ok\") == \"ok\" && extract(1) == \"missing\")
                precondition(parse(\"3\") == 3 && parse(nil) == 0 && parse(\"-1\") == 0)
                precondition(mutableOptional(2) == 3 && mutableOptional(nil) == 0)
                precondition(mutablePattern(reply) == 201 && mutablePattern(.empty) == 0)
                precondition(mutableLoop([reply, .empty, reply]) == 402)
                precondition(countOK([reply, .empty, reply]) == 4)
                precondition(code(reply) == 200 && code(.empty) == 0 && code(.missing) == 0)
                precondition(classify(1) == \"small\" && classify(2) == \"small\")
                precondition(classify(0) == \"zero\" && countdown(4) == 0)
                precondition(invoke(\"increment\") == 5 && invoke(\"missing\") == -1)
                precondition(firstValue([]) == 0 && firstValue([9]) == 9)
                precondition(Child(name: \"test\").describe() == \"test\")
                precondition(Cross.at(height: 8).doubledWidth() == 8)
                precondition(Line.allCases.count == 2 && Line.off.rawValue == \"Off\")
                precondition(answer() == 42 && answer(\"ok\") == \"ok\")
                precondition(twice == [2, 4, 6] && sorted == [3, 2, 1] && addOne(3) == 4)
                precondition(upper == [\"A\", \"B\"])
                precondition(lungs(at: -1) == 0 && lungs(at: 12) == 0)
                precondition(abs(lungs(at: 2) - 0.5) < 1e-12)
                precondition(lungs(at: 4) == 1 && lungs(at: 5) == 1 && lungs(at: 11) == 0)
                precondition(change() == 7 && greeting(\"pair\") == \"onetwo\")
                precondition(scaled(8, by: 3) == 12)
                var counter = Counter(value: 0)
                counter.value = 1
                precondition(counter.value == 1)"))
    (when (= "Mac OS X" (System/getProperty "os.name"))
      (compile-and-run! dir "prayer"
        (compiler/compile-source swift (slurp (fs/file spec/root "test/prayer.swift.clo"))))
      (let [source (fs/file dir "touches.swift")]
        (spit source (compiler/compile-source swift (slurp (fs/file spec/root "test/touches.swift.clo"))))
        (p/shell {:shutdown p/destroy} "swiftc" "-warnings-as-errors" "-module-cache-path"
                 (str (fs/path dir "cache")) "-typecheck" (str source))))
    (println "Verified Swift fragments and native Swift execution")))
