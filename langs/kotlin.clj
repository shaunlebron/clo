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
    (simple-symbol? t)
    (if (str/ends-with? (name t) "?")
      (str (common/variable (symbol (str/replace (name t) #"\?$" ""))) "?")
      (common/variable t))
    :else (check false "Expected a Kotlin type" t)))

(def access #{:private :protected :internal :public})

(defn modifiers [allowed mods]
  (check (and (every? allowed mods) (= (count mods) (count (set mods)))
              (<= (count (filter access mods)) 1)
              (<= (count (filter #{:final :open :abstract} mods)) 1))
         "Invalid Kotlin modifiers" *form*)
  (apply str (map #(str (name %) " ") (remove #{:val :var} mods))))

(defn binding-text [scope {:keys [target type mods init? value]}]
  (let [param? (= scope :parameter)
        mutable? (some #{:var} mods)
        allowed (case scope
                  :parameter #{}
                  :local #{:val :var}
                  :module #{:private :internal :public :val :var :const}
                  :field (into access [:val :var :override :open :final :const]))]
    (check (and (simple-symbol? target) (if param? type (or type init?))
                (not (and mutable? (some #{:val :const} mods))))
           "Expected a Kotlin name and type or initializer" target)
    (str (modifiers allowed mods)
         (when-not param? (if mutable? "var " "val "))
         (identifier target) (when type (str ": " (type-name type)))
         (when init? (str " = " (expr value))))))

(defn bindings-text [scope items]
  (check (vector? items) "Expected a binding vector" *form*)
  (if (= scope :parameter)
    (str/join ", " (map #(binding-text scope %) (syntax/bindings items)))
    (str/join "\n"
      (for [group (syntax/declaration-groups items)]
        (str (syntax/field-spacing items group (first group))
             (str/join "\n" (map #(binding-text scope %) (syntax/bindings group compiler/*dialect*))))))))

;;——————————————————————————————————————————————————————————————————————————————
;; Expressions and loops
;;——————————————————————————————————————————————————————————————————————————————

(defn literal [x]
  (cond
    (nil? x) "null"
    (string? x) (str/replace (pr-str x) "$" "\\$")
    :else (check false "Expected a Kotlin literal" x)))

(defn variable [x]
  (check (simple-symbol? x) "Expected a Kotlin name" x)
  (str/join "?." (map #(common/variable (with-meta (symbol %) (meta x)))
                      (str/split (str x) #"\?\." -1))))

(defn call [f args]
  (check (or (simple-symbol? f) (common/generic? f)) "Expected a Kotlin callable" *form*)
  (str (if (common/generic? f) (type-name f) (variable f))
       "(" (str/join ", " (map expr args)) ")"))

(defn method-call [owner member & args]
  (check (and (simple-symbol? member) (re-matches #"\??\..+" (str member))) "Expected .method" *form*)
  (str (expr owner) (if (str/starts-with? (name member) "?") "?." ".")
       (call (symbol (str/replace (name member) #"^\??\." "")) args)))

(def expressions
  (merge common/expressions
    {'call method-call
     'str (fn [& parts] (common/string-template #(str "${" (expr %) "}") parts))
     'if (fn [test yes no] (str "(if (" (expr test) ") " (expr yes) " else " (expr no) ")"))
     'is #(str "(" (expr %1) " is " (type-name %2) ")")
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

(def statements
  (merge common/statements
    {'when (fn [test & forms] (str "if (" (expr test) ") " (common/block forms)))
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

(defn function [owner items]
  (let [[id mods tail] (syntax/typed-name items)
        typed? (= :clothe/type (first tail))
        [params & forms] (if typed? (drop 2 tail) tail)
        abstract? (or (some #{:abstract} mods) (and (= owner 'definterface) (empty? forms)))]
    (check (not (and abstract? (seq forms))) "Unexpected body on an abstract function" items)
    (str (modifiers (if (= owner :module)
                      #{:private :internal :public :suspend :inline}
                      (into access [:open :abstract :override :final :suspend :inline :operator])) mods)
         "fun " (identifier id) "(" (bindings-text :parameter params) ")"
         (when typed? (str ": " (type-name (second tail))))
         (when-not abstract? (str " " (body forms))))))

(defn member [owner x]
  (cond
    (vector? x) (bindings-text :field x)
    (not (seq? x)) (check false "Expected a Kotlin member" x)
    (#{'defobject 'definterface 'defclass} (first x)) (definition x)
    :else (function owner x)))

(defn aggregate [& items]
  (let [owner (first *form*)
        [id mods tail] (syntax/named items)
        inherits? (= :clothe/type (first tail))
        [parents members] (if inherits? (split-with #(or (symbol? %) (common/generic? %)) (rest tail))
                              [nil tail])
        members (remove #(and (vector? %) (empty? %)) members)]
    (check (or (not inherits?) (seq parents)) "Expected interfaces after the colon" *form*)
    (str (modifiers (if (= owner 'defclass) (into access [:open :abstract :final]) access) mods)
         (case owner defclass "class " defobject "object " definterface "interface ")
         (identifier id)
         (when parents (str " : " (str/join ", " (map type-name parents))))
         (when (seq members)
           (str " " (common/braces (syntax/lines #(member owner %) members)))))))

(defn top-level [form]
  (if (syntax/decl-form? form) (compiler/emit-bindings :module form) (definition form)))

{:id :kt
 :typed? true
 :readers {"(" common/read-case :group-commas {"(" ::reader/comma}
           :number (fn [_ text loc]
                     (or (reader/number-value text loc)
                         (when (re-matches #"[+-]?\d+(?:L|(?:\.\d+)?[Ff])" text)
                           (reader/->NumericLiteral text "" nil))))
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
          'defn (fn [& items] (function :module items))
          'defclass aggregate 'definterface aggregate 'defobject aggregate}
 :fragment (partial syntax/fragment top-level)
 :prepare (fn [forms _] forms)
 :valid-module? seq
 :definition (fn [_ form] (str (top-level form) "\n"))}
