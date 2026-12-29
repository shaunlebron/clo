(ns clothe.kotlin
  (:require [clothe.common :as common]
            [clothe.compile :as compiler :refer [*form* definition expr statement]]
            [clothe.reader :as reader]
            [clothe.syntax :as syntax :refer [check identifier]]
            [clojure.string :as str]))

;;——————————————————————————————————————————————————————————————————————————————
;; Types and declarations
;;——————————————————————————————————————————————————————————————————————————————

(defn type-name [t]
  (cond
    (common/generic? t) (common/generic-text (common/variable (:base t)) type-name (:args t))
    (and (seq? t) (= 'fn (first t)))
    (let [[_ colon result params] t]
      (check (and (= 4 (count t)) (= :clothe/type colon) (vector? params))
             "Expected (fn: Result [Parameter ...])" t)
      (str "(" (str/join ", " (map type-name params)) ") -> " (type-name result)))
    (simple-symbol? t)
    (if (str/ends-with? (name t) "?")
      (str (common/variable (symbol (str/replace (name t) #"\?$" ""))) "?")
      (common/variable t))
    :else (check false "Expected a Kotlin type" t)))

(def access #{:private :protected :internal :public})

(defn annotation [a]
  (str "@" (if (seq? a) (expr a) (common/variable a))))

(defn modifiers [allowed entries]
  (let [mods (syntax/modifier-words entries)]
    (check (and (every? allowed mods) (= (count mods) (count (set mods)))
                (<= (count (filter access mods)) 1)
                (<= (count (filter #{:final :open :abstract} mods)) 1))
           "Invalid Kotlin modifiers" *form*)
    (syntax/modifier-prefix entries annotation)))

(defn binding-text [scope {:keys [target type mods init? value]}]
  (let [constructor? (= scope :constructor)
        param? (or (= scope :parameter)
                   (and constructor? (not-any? #{:val :var} mods)))
        mutable? (some #{:var} mods)
        allowed (case scope
                  :parameter #{}
                  :constructor (into access [:val :var :override])
                  :local #{:val :var}
                  :module #{:private :internal :public :val :var :const}
                  :field (into access [:val :var :override :open :final :const :lateinit]))]
    (check (and (simple-symbol? target) (if (or param? constructor?) type (or type init?))
                (or (not constructor?) (empty? (syntax/modifier-words mods)) (not param?))
                (or (not (some #{:lateinit} mods)) (and mutable? type (not init?)))
                (not (and mutable? (some #{:val :const} mods))))
           "Expected a Kotlin name and type or initializer" target)
    (str (modifiers allowed mods)
         (when-not (or param? (some #{:val :var} mods)) "val ")
         (identifier target) (when type (str ": " (type-name type)))
         (when init? (str " = " (expr value))))))

(defn bindings-text [scope items]
  (check (vector? items) "Expected a binding vector" *form*)
  (if (#{:constructor :parameter} scope)
    (str/join ", " (map #(binding-text scope %) (syntax/bindings items compiler/*dialect*)))
    (str/join "\n"
      (for [group (syntax/declaration-groups items)]
        (str (syntax/field-spacing items group (first group))
             (str/join "\n" (map #(binding-text scope %) (syntax/bindings group compiler/*dialect*))))))))

;;——————————————————————————————————————————————————————————————————————————————
;; Expressions and loops
;;——————————————————————————————————————————————————————————————————————————————

(defn read-number [_ text loc]
  (or (reader/number-value text loc)
      (when-let [[_ hex binary decimal suffix]
                 (re-matches #"(?:0[xX]([\da-fA-F]+(?:_+[\da-fA-F]+)*)|0[bB]([01]+(?:_+[01]+)*)|(0|[1-9]\d*(?:_+\d+)*))([uU]L?)" text)]
        (let [digits (str/replace (or hex binary decimal) "_" "")
              radix (cond hex 16 binary 2 :else 10)]
          (reader/->NumericLiteral text suffix (BigInteger. digits radix))))
      (when (re-matches #"[+-]?\d+(?:L|(?:\.\d+)?[Ff])" text)
        (reader/->NumericLiteral text "" nil))))

(defn literal [x]
  (cond
    (nil? x) "null"
    (string? x) (str/replace (pr-str x) "$" "\\$")
    :else (check false "Expected a Kotlin literal" x)))

(defn variable [x]
  (check (simple-symbol? x) "Expected a Kotlin name" x)
  (if-let [[_ owner method] (re-matches #"([^:]+)::([^:]+)" (str x))]
    (str (common/variable (symbol owner)) "::" (common/variable (symbol method)))
    (str/join "?." (map #(common/variable (with-meta (symbol %) (meta x)))
                        (str/split (str x) #"\?\." -1)))))

(defn call [f args]
  (check (or (simple-symbol? f) (common/generic? f)) "Expected a Kotlin callable" *form*)
  (str (if (common/generic? f) (type-name f) (variable f))
       "(" (str/join ", " (map expr args)) ")"))

(defn method-call [owner member & args]
  (check (and (simple-symbol? member) (re-matches #"\??\..+" (str member))) "Expected .method" *form*)
  (str (expr owner) (if (str/starts-with? (name member) "?") "?." ".")
       (call (symbol (str/replace (name member) #"^\??\." "")) args)))

(declare member)

(defn lambda [params & forms]
  (syntax/untyped-parameters params)
  (let [args (when (seq params) (str " " (str/join ", " (map identifier params)) " ->"))
        lines (syntax/lines #(if (seq? %) (statement %) (expr %)) forms)]
    (if (or (next forms) (str/includes? lines "\n"))
      (str "{" args (subs (common/braces lines) 1))
      (str "{" args (if (seq forms) (str " " lines " ") (when args " ")) "}"))))

(defn object-expression [parent & members]
  (str "object : " (if (seq? parent) (expr parent) (type-name parent)) " "
       (common/braces (syntax/lines #(member 'defobject %) members))))

(def expressions
  (merge common/expressions
    {'call method-call
     'fn lambda
     'object object-expression
     'as #(str "(" (expr %1) " as " (type-name %2) ")")
     'str (fn [& parts] (common/string-template #(str "${" (expr %) "}") parts))
     'if (fn [test yes no] (str "(if (" (expr test) ") " (expr yes) " else " (expr no) ")"))
     'is #(str "(" (expr %1) " is " (type-name %2) ")")
     'nil? #(str "(" (expr %) " == null)")
     'some? #(str "(" (expr %) " != null)")
     '=== (common/binary "===") '!== (common/binary "!==")
     (symbol "?:") (common/binary "?:")
     'bit-and (common/binary "and") 'bit-or (common/binary "or")
     'bit-xor (common/binary "xor") 'bit-shift-left (common/binary "shl")
     'bit-shift-right (common/binary "shr")}))

(defn body [forms]
  (if (seq forms) (common/block forms) "{}"))

(defn branch [x]
  (if (and (seq? x) (= 'do (first x))) (body (rest x)) (body [x])))

(defn switch [subject & clauses]
  (let [arms (common/switch-arms clauses common/take-label)]
    (check (seq arms) "Expected when branches" *form*)
    (str "when (" (expr subject) ") "
         (common/braces
           (syntax/lines (fn [[labels action]]
                           (str (if labels (str/join ", " (map expr labels)) "else")
                                " -> " (branch action))) arms)))))

(defn iteration [items & forms]
  (check (vector? items) "Expected loop bindings" *form*)
  (let [[id & tail] items
        typed? (= :clothe/type (first tail))
        [source & more] (if typed? (drop 2 tail) tail)]
    (check (and (simple-symbol? id) (some? source) (not (keyword? source))) "Expected a loop binding and source" *form*)
    (str "for (" (identifier id) (when typed? (str ": " (type-name (second tail)))) " in "
         (when (= 'dotimes (first *form*)) "0 until ") (expr source) ") "
         (body (common/iteration-body more forms)))))

(defn try-body [& forms]
  (let [[main clauses] (split-with #(not (and (seq? %) (#{'catch 'finally} (first %)))) forms)
        [catches tail] (split-with #(and (seq? %) (= 'catch (first %))) clauses)]
    (check (and (seq clauses)
                (or (empty? tail)
                    (and (= 1 (count tail)) (seq? (first tail)) (= 'finally (ffirst tail)))))
           "Expected catches or a final finally block" *form*)
    (str "try " (body main)
         (apply str (for [[_ t n & xs] catches]
                      (str " catch (" (identifier n) ": " (type-name t) ") " (body xs))))
         (when (seq tail) (str " finally " (body (rest (first tail))))))))

(def statements
  (merge common/statements
    {'try try-body
     'when (fn [test & forms] (str "if (" (expr test) ") " (common/block forms)))
     'if #(str "if (" (expr %1) ") " (branch %2) " else " (branch %3))
     'case switch
     'while (fn [test & forms] (str "while (" (expr test) ") " (common/block forms)))
     'clothe/do-while (common/post-test :while
                        (fn [forms test] (str "do " (body forms) " while (" (expr test) ")")))
     'do (fn [& forms] (str "run " (common/block forms)))
     'throw #(str "throw " (expr %))
     'doseq iteration 'dotimes iteration}))

;;——————————————————————————————————————————————————————————————————————————————
;; Functions and classes
;;——————————————————————————————————————————————————————————————————————————————

(defn function [owner form]
  (let [explicit? (syntax/decl-form? form)
        items (if (or explicit? (= owner :module)) (rest form) form)
        [id mods tail] (syntax/typed-name items)
        typed? (= :clothe/type (first tail))
        [params & forms] (if typed? (drop 2 tail) tail)
        decl? (or explicit?
                  (and (= owner 'definterface) (empty? forms)))]
    (check (not (and decl? (seq forms))) "Unexpected body on a Kotlin function declaration" form)
    (str (syntax/modifier-prefix mods annotation)
         "fun " (identifier id) "(" (bindings-text :parameter params) ")"
         (when typed? (str ": " (type-name (second tail))))
         (when-not decl? (str " " (body forms))))))

(defn member [owner x]
  (cond
    (vector? x) (bindings-text :field x)
    (not (seq? x)) (check false "Expected a Kotlin member" x)
    (#{'defobject 'definterface 'defclass} (first x)) (definition x)
    (and (= owner 'defclass) (= 'init (first x)) (not (vector? (second x)))
         (not (#{:clothe/type '|} (second x))))
    (str "init " (body (rest x)))
    :else (function owner x)))

(defn aggregate [& items]
  (let [owner (first *form*)
        [id mods tail] (syntax/named items)
        ctor? (= :constructor (first tail))
        params (when ctor? (second tail))
        tail (if ctor? (drop 2 tail) tail)
        extends? (= :extends (first tail))
        base (when extends? (second tail))
        tail (if extends? (drop 2 tail) tail)
        inherits? (= :clothe/type (first tail))
        [parents members] (if inherits? (split-with #(or (symbol? %) (common/generic? %)) (rest tail))
                              [nil tail])
        members (remove #(and (vector? %) (empty? %)) members)]
    (check (or (not inherits?) (seq parents)) "Expected interfaces after the colon" *form*)
    (check (or (not ctor?) (and (= owner 'defclass) (vector? params)))
           "Expected a class constructor vector" *form*)
    (check (or (not extends?) (and (not= owner 'definterface) (seq? base)))
           "Expected a superclass constructor call" *form*)
    (str (modifiers (if (= owner 'defclass) (into access [:open :abstract :final]) access) mods)
         (case owner defclass "class " defobject "object " definterface "interface ")
         (identifier id)
         (when ctor? (str "(" (bindings-text :constructor params) ")"))
         (when (or base parents)
           (str " : " (str/join ", " (concat (when base [(expr base)]) (map type-name parents)))))
         (when (seq members)
           (str " " (common/braces (syntax/lines #(member owner %) members)))))))

(defn declaration [& items]
  (if (vector? (first items))
    (compiler/emit-bindings :module *form*)
    (function :module *form*)))

{:id :kt
 :typed? true
 :prefixes {"@" 'kt/annotation}
 :reader-errors {'kt/annotation "Write a Kotlin annotation with @"}
 :readers {"(" common/read-case :group-commas {"(" ::reader/comma}
           :token (partial common/annotation-token 'kt/annotation "Kotlin")
           :annotations (partial common/declaration-annotations 'kt/annotation "Kotlin")
           :number read-number
           :symbol-pattern #"[?]:" :generic common/read-generic}
 :identifier variable
 :literal literal
 :call call
 :end ""
 :expressions expressions
 :statements statements
 :declaration binding-text
 :module {'package #(str "package " (common/variable %))
          'import #(str "import " (common/variable %))
          'decl declaration
          'defn (fn [& _] (function :module *form*))
          'defclass aggregate 'definterface aggregate 'defobject aggregate}
 :fragment (partial syntax/fragment definition)
 :prepare (fn [forms _] forms)
 :valid-module? seq
 :definition (fn [_ form] (str (definition form) "\n"))}
