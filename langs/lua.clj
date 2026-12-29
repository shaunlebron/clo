(ns clothe.lua
  (:require [clothe.common :as common]
            [clothe.compile :refer [*form* expr statement]]
            [clothe.reader :as reader]
            [clothe.scripts :as s]
            [clothe.syntax :as syntax :refer [check]]
            [clojure.string :as str]))

;;——————————————————————————————————————————————————————————————————————————————
;; Patterns
;;——————————————————————————————————————————————————————————————————————————————

(def regex-escapes
  {"\\d" "%d" "\\D" "%D" "\\s" "%s" "\\S" "%S"
   "\\w" "[%w_]" "\\W" "[^%w_]"
   "\\n" "\n" "\\r" "\r" "\\t" "\t"})

(defn pattern-atom [token loc]
  (cond
    (regex-escapes token) (regex-escapes token)
    ;; Lua's dot also matches line breaks.
    (= token ".") "[^\r\n]"
    (re-matches #"\[\^?(?:[A-Za-z0-9_ ](?:-[A-Za-z0-9])?)++\]" token)
    (do
      (doseq [[_ a b] (re-seq #"(.)-(.)" token)]
        (when (pos? (compare a b)) (reader/fail loc "Descending regex range")))
      token)
    (re-matches #"\\[.*+?^$()\[\]-]" token) (str "%" (subs token 1))
    (re-matches #"\\[\\/\"{}|]" token) (subs token 1)
    (#{"%" "-"} token) (str "%" token)
    (re-matches #"[ -~&&[^|(){}\[\]^$\\]]" token) token
    :else (reader/fail loc (str "Unsupported Lua regex token " token))))

(defn read-regex [_ text loc]
  (when (str/starts-with? text "(?")
    (reader/fail loc "Lua patterns do not support regex modifiers or special groups"))
  ;; A Lua repetition applies to exactly one character class.
  (loop [[token & more] (re-seq #"(?s)\\.|\[[^\]\\]*\]|." text)
         out (StringBuilder.)
         repeatable? false]
    (cond
      (nil? token) (reader/->NativeString "" (str out))
      (or (and (= token "^") (zero? (.length out)))
          (and (= token "$") (empty? more)))
      (recur more (.append out token) false)
      (#{"*" "+" "?"} token)
      (if repeatable?
        (recur more (.append out token) false)
        (reader/fail loc (str "Unexpected Lua regex quantifier " token)))
      :else (recur more (.append out (pattern-atom token loc)) true))))

(defn literal [x]
  (if (reader/native-string? x)
    (expr (:text x))
    (s/literal "nil" "{" "}" #(str "[" %1 "] = " %2) x)))

;;——————————————————————————————————————————————————————————————————————————————
;; Tables and methods
;;——————————————————————————————————————————————————————————————————————————————

(defn concat-text [& xs]
  (if (seq xs)
    (str "(" (str/join " .. " (map #(if (string? %) (expr %) (str "tostring(" (expr %) ")")) xs)) ")")
    "\"\""))

;; A false or nil true-branch must not evaluate the other branch.
(defn choice [test yes no]
  (str "(function() if " (expr test) " then return " (expr yes)
       " else return " (expr no) " end end)()"))

(defn scope [head text] (str head "\n" (s/indent text) "\nend"))

(defn function-text [name params forms]
  (let [head (str name "(" (s/parameters params) ")")]
    (if (seq forms) (scope head (s/function-body forms)) (str head " end"))))

(defn colon-call [receiver method args]
  (str (s/receiver receiver) ":" (s/id method) (s/args args)))

(defn call [op args]
  (check (not= op 'clothe/values) "Use multiple values in a return or multiple assignment" *form*)
  (if-let [[_ owner method] (and (simple-symbol? op) (re-matches #"([^:]+):([^:]+)" (name op)))]
    (colon-call (symbol owner) (symbol method) args)
    (s/call op args)))

(defn method-call [receiver step & args]
  (if (keyword? step)
    (colon-call receiver (symbol (name step)) args)
    (apply s/method-call receiver step args)))

(def expressions
  (merge s/expressions
    {'not= (common/binary "~=")
     'and (common/infix "and") 'or (common/infix "or")
     'nil? #(str "(" (expr %) " == nil)")
     'some? #(str "(" (expr %) " ~= nil)")
     'not #(str "(not " (expr %) ")")
     'if choice
     'str concat-text
     'count #(str "(#" (expr %) ")")
     'call method-call
     'fn (fn [params & forms] (function-text "function" params forms))}))

;;——————————————————————————————————————————————————————————————————————————————
;; Functions and callbacks
;;——————————————————————————————————————————————————————————————————————————————

(defn read-parens [_ items loc]
  (cond
    (and (= 'return (first items)) (= ::reader/comma (get items 2)))
    (list 'return (s/read-results (rest items) loc))
    (= ::reader/comma (second items)) (s/read-results items loc)
    :else (apply list (remove #{::reader/comma} items))))

(defn bind [prefix constant? x value]
  (when (s/results? value)
    (check (vector? x) "Expected multiple binding names" *form*))
  (let [names (if (vector? x) x [x])]
    (check (seq names) "Expected binding names" *form*)
    (str prefix (s/comma (map #(str (s/id %) (when constant? " <const>")) names))
         " = " (s/result-text value))))

(defn assign [target & args]
  (if (vector? target)
    (apply bind "" false target args)
    (apply s/assignment target args)))

(defn declaration [x & xs]
  (let [[mods [params & forms]] (syntax/split-modifiers xs)
        global? (= [:global] mods)]
    (check (or global? (empty? mods)) "Expected global or no modifier" xs)
    (function-text (str (when-not global? "local ") "function " (s/id x)) params forms)))

(defn conditional [test yes no]
  (scope (str "if " (expr test) " then\n" (s/indent (s/branch yes)) "\nelse")
         (s/branch no)))

;;——————————————————————————————————————————————————————————————————————————————
;; Iteration
;;——————————————————————————————————————————————————————————————————————————————

(defn each [x source text]
  (scope (str "for " (if (vector? x)
                       (str (s/names x) " in " source)
                       (str "_, " (s/id x) " in ipairs(" source ")")) " do") text))

(merge s/script
  {:id :lua
   :declaration
   (fn [scope {:keys [mods target type init? value]}]
     (check (nil? type) "Unexpected type in declaration" *form*)
     (let [global? (= [:global] mods)]
       (check (and init? (or (empty? mods) (#{[:local] [:const] [:local :const]} (vec mods))
                             (and global? (= scope :module))))
              "Expected an initialized Lua binding" *form*)
       (bind (if global? "" "local ") (some #{:const} mods) target value)))
   :readers {"#\"" read-regex "(" read-parens :group-commas {"(" ::reader/comma}}
   :reader-errors {'lua/values "Use (x, y) for multiple Lua values"
                   'clothe/values "Use commas between values"}
   :call call
   :comment "--"
   :binding s/names
   :literal literal
   :expressions expressions
   :module {'defn declaration}
   :statements
   (merge s/statements
     {'return s/return-results
      'set! assign
      'defn declaration
      'if conditional
      'when (fn [test & xs] (scope (str "if " (expr test) " then") (s/body xs)))
      'repeat (common/post-test :until
                (fn [forms test]
                  (str "repeat\n" (s/indent (s/body forms)) "\nuntil " (expr test))))
      'while (fn [test & xs] (scope (str "while " (expr test) " do") (s/body xs)))
      'dotimes (s/iteration #(scope (str "for " (s/id %1) " = 0, " %2 " - 1 do") %3))
      'doseq (s/iteration each)})})
