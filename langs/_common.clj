(ns clo.common
  "Translations shared by the C and Swift examples."
  (:require [clo.reader :as reader]
            [clo.operators :as operators]
            [clo.syntax :as syntax]
            [clo.compile :refer [*dialect* *form* expr statement require-form]]
            [clojure.string :as str]))

;;——————————————————————————————————————————————————————————————————————————————
;; Core vocabulary
;;——————————————————————————————————————————————————————————————————————————————

(def core-forms
  '#{ns decl def defn let var const local do
     if when cond
     while dotimes break continue return
     yield await
     get get-in set! set-in! str
     = not= and or not
     clo/->})

;; Targets that use these spellings can recognize them after substitution.
(def boolean-symbols #{(symbol "true") (symbol "false")})

;;——————————————————————————————————————————————————————————————————————————————
;; Generic applications
;;——————————————————————————————————————————————————————————————————————————————

(defrecord Generic [base args])

(defn generic? [x] (instance? Generic x))

(defn read-generic [_ [base & args] loc]
  (when-not (and (symbol? base) (seq args))
    (reader/fail loc "Expected <Name argument ...>"))
  (->Generic base args))

(defn generic-text [base emit args]
  (str base "<" (str/join ", " (map emit args)) ">"))

;;——————————————————————————————————————————————————————————————————————————————
;; Grouped names
;;——————————————————————————————————————————————————————————————————————————————

(defn typed-group
  ([items] (apply typed-group (split-with simple-symbol? items)))
  ([names [marker t & tail :as items]]
   (require-form (and (seq names) (= marker :clo/type) t) "Expected name: type" items)
   (when (next names)
     (doseq [x names]
       (require-form (empty? (dissoc (meta x) :row :col :end-row :end-col ::reader/blank-lines ::reader/after))
                     "Annotate attributed names separately" x)))
   [names t tail]))

(defn typed-pairs [items]
  (for [group (if (vector? items) (syntax/declaration-groups items) [items])
        :let [[names t tail] (typed-group group)
              _ (syntax/end-declaration items tail)]
        id names]
    [id t]))

;;——————————————————————————————————————————————————————————————————————————————
;; Names and calls
;;——————————————————————————————————————————————————————————————————————————————

(defn identifier [x]
  (require-form (and (simple-symbol? x) (re-matches #"[a-zA-Z_]\w*(?:-\w+)*" (name x)))
                "Expected an identifier" x)
  (str/replace (name x) "-" "_"))

;; Java and Kotlin opt into the same @ syntax with distinct reader tags.
(defn annotation-token [tag language s loc]
  (cond
    (re-matches #"@[A-Za-z_]\w*(?:\.[A-Za-z_]\w*)*" s)
    (with-meta (list tag (symbol (subs s 1))) loc)
    :else (reader/fail loc (str "Unexpected " language " token " s))))

(defn declaration-annotations [tag language items]
  (reader/declaration-annotations
    (fn [x]
      (when (and (seq? x) (= tag (first x)))
        (let [a (second x)]
          (syntax/check (or (simple-symbol? a) (and (seq? a) (simple-symbol? (first a))))
                        (str "Expected a " language " annotation name") x)
          a)))
    items))

(defn member [owner token source]
  (let [[_ access field] (re-matches #"(->|\.)(.+)" (str token))]
    (require-form field "Expected a member name" source)
    (when (= access "->")
      (require-form (:pointer-members? *dialect*)
                    (str "Pointer member access is unavailable in " (:id *dialect*)) source))
    (str owner access (identifier (with-meta (symbol field) (meta source))))))

(defn member-steps [x]
  (str/split (str x) #"(?=->|\.)"))

(defn member-path [root steps source]
  (reduce #(member %1 %2 source) root steps))

(defn variable [x]
  (let [[root & steps] (member-steps x)]
    (member-path (identifier (with-meta (symbol root) (meta x))) steps x)))

(defn selector [owner step]
  (if (and (symbol? step) (re-find #"^(\.|->)" (str step)))
    (member-path owner (member-steps step) step)
    (str owner "[" (expr step) "]")))

(defn access-path [root steps member markers trailing?]
  (require-form (and (vector? steps) (seq steps)) "Expected a nonempty path" steps)
  (loop [s (expr root), [x & more :as xs] (seq steps), marker? false]
    (cond
      (empty? xs) s
      (markers x)
      (do (require-form (and (not marker?) (or (seq more) (and trailing? (> (count steps) 1)))) "Misplaced optional marker" steps)
          (recur (str s x) more true))
      (and (symbol? x) (str/starts-with? (str x) "?."))
      (do (require-form (not marker?) "Repeated optional marker" steps)
          (recur (str s "?" (member (with-meta (symbol (subs (str x) 1)) (meta x)))) more false))
      (and (symbol? x) (str/starts-with? (str x) "."))
      (recur (str s (member x)) more false)
      :else (recur (selector s x) more false))))

(defn call [f args]
  (require-form (symbol? f) "Expected a function name" f)
  (str (variable f) "(" (str/join ", " (map expr args)) ")"))

;;——————————————————————————————————————————————————————————————————————————————
;; Conditions and operators
;;——————————————————————————————————————————————————————————————————————————————

;; Both contexts can use ordinary if once the clauses are paired.
(defn branches [[test value & more :as clauses]]
  (require-form (and (seq clauses) (even? (count clauses))) "Expected cond pairs" clauses)
  (cond
    (= :else test) (do (require-form (empty? more) "Expected :else last" clauses) value)
    (seq more) (list 'if test value (branches more))
    :else (list 'when test value)))

(defn read-directive [{:keys [id module]} [head & args] loc]
  (let [op (when (simple-symbol? head) (symbol "pp" (name head)))]
    (when-not (contains? module op)
      (reader/fail loc (str "Unknown preprocessor directive " head " in " id)))
    (cons op args)))

(defn build-condition [leaf form]
  (let [options (when (seq? form) (get-in *dialect* [:operators (str (first form))]))
        role (:logical options)]
    (when role
      (require-form (operators/fixity options (count (rest form))) "Invalid logical build condition" form))
    (cond
      (and (= :not role) (= 2 (count form)))
      (str "!" (build-condition leaf (second form)))
      (and (#{:and :or} role) (<= 3 (count form)))
      (str "(" (str/join (if (= :and role) " && " " || ")
                         (map #(build-condition leaf %) (rest form))) ")")
      (and (seq? form) (= 'not (first form)) (= 2 (count form)))
      (str "!" (build-condition leaf (second form)))
      (and (seq? form) (= 'clo/prefix (first form))
           (#{"!" "not"} (second form)) (= 3 (count form)))
      (str "!" (build-condition leaf (nth form 2)))
      (and (seq? form) (#{'and 'or} (first form)) (<= 3 (count form)))
      (str "(" (str/join (if (= 'and (first form)) " && " " || ")
                         (map #(build-condition leaf %) (rest form))) ")")
      (and (seq? form) (= 'clo/infix (first form))
           (#{"&&" "||" "and" "or"} (second form)) (<= 4 (count form)))
      (str "(" (str/join (if (#{"&&" "and"} (second form)) " && " " || ")
                         (map #(build-condition leaf %) (drop 2 form))) ")")
      :else (leaf form))))

(defn build-branches [forms]
  (let [two? (= 'pp/if (first *form*))]
    (require-form (if two? (= 2 (count forms)) (seq forms)) "Invalid build condition" *form*)
    (if two? [[(first forms)] [(second forms)]] [forms])))

(defn string-template [hole parts]
  (str "\""
       (apply str (for [part parts]
                    (if (string? part)
                      (let [quoted (expr part)] (subs quoted 1 (dec (count quoted))))
                      (hole part))))
       "\""))

(defn binary [op]
  (fn [a b] (str "(" (expr a) " " op " " (expr b) ")")))

(defn operator-operand [x]
  (let [text (expr x)
        handler (when (seq? x) (get-in *dialect* [:expressions (first x)]))]
    (if (:clo/raw-expression (meta handler)) (str "(" text ")") text)))

(defn prefix-text [op & args]
  (require-form (and (string? op) (re-matches #"(?:[!#%&*+./:<=>?@^|~-]+|[A-Za-z_]\w*)" op))
                "Expected a literal prefix operator" *form*)
  (require-form (= 1 (count args)) "Expected one prefix operand" *form*)
  (let [text (operator-operand (first args))
        ;; Keep unary signs from joining into ++ or -- tokens.
        joined? (and (re-find #"[+-]$" op) (re-find #"^[+-]" text)
                     (= (last op) (first text)))]
    (str op (when (re-find #"\w$" op) " ")
         (if joined? (str "(" text ")") text))))

(defn prefix-call [op & args]
  (str "(" (apply prefix-text op args) ")"))

(defn postfix-text [op & args]
  (require-form (and (string? op) (re-matches #"[!%&*+./:<=>?@^|~-]+" op))
                "Expected a literal postfix operator" *form*)
  (require-form (= 1 (count args)) "Expected one postfix operand" *form*)
  (let [x (first args)
        text (operator-operand x)]
    (str (if (and (reader/numeric-literal? x) (re-find #"^[+-]" text))
           (str "(" text ")") text) op)))

(defn postfix-call [op & args]
  (str "(" (apply postfix-text op args) ")"))

(defn operator-options [token]
  (or (get (:operators *dialect*) token)
      (some (fn [[head options]] (when (= token (:token options head)) options))
            (:operators *dialect*))))

(defn infix-text [op & args]
  (require-form (and (string? op)
                    (re-matches #"(?:[!%&*+./:<=>?@^|~-]+|!?[A-Za-z_]\w*(?: [A-Za-z_]\w*)*)" op))
                "Expected a literal infix operator" *form*)
  (require-form (<= 2 (count args)) "Expected at least two infix operands" *form*)
  (let [options (operator-options op)
        power? (:signed-operands options)
        operand (fn [x]
                  (let [text (operator-operand x)]
                    (if (and power? (reader/numeric-literal? x) (re-find #"^[+-]" (:text x)))
                      (str "(" text ")")
                      text)))]
    (str/join (str " " op " ") (map operand args))))

(defn infix-call [op & args]
  (if (= :left (:grouping (operator-options op)))
    (do (require-form (<= 2 (count args)) "Expected at least two infix operands" *form*)
        (reduce #(str "(" %1 " " op " " %2 ")") (map operator-operand args)))
    (str "(" (apply infix-text op args) ")")))

(defn operator-statement [position op args]
  (str (apply (case position :prefix prefix-text :postfix postfix-text :infix infix-text) op args)
       (:end *dialect*)))

(defn thread-first [[_ & args]]
  (macroexpand-1 (list* '-> args)))

(def expressions
  (assoc {}
         'clo/infix infix-call
         'clo/prefix prefix-call
         'clo/postfix postfix-call
         'if (fn [test yes no] (str "(" (expr test) " ? " (expr yes) " : " (expr no) ")"))
         'cond (fn [& clauses] (expr (branches clauses)))
         'get (fn [x step] (selector (expr x) step))
         'get-in (fn [x path]
                   (require-form (and (vector? path) (seq path)) "Expected a nonempty path" path)
                   (reduce selector (expr x) path))
         'clo/-> (fn [& args] (expr (thread-first (cons 'clo/-> args))))))

;;——————————————————————————————————————————————————————————————————————————————
;; Simple function bodies
;;——————————————————————————————————————————————————————————————————————————————

(def indent-unit "  ")

(defn braces [lines]
  (str "{\n" (str/replace lines #"(?m)^(?=.)" indent-unit) "\n}"))

(defn block [forms]
  (require-form (seq forms) "Expected a block body" forms)
  (braces (syntax/lines statement forms)))

(defn type-name [t]
  (cond
    (string? t) t
    (generic? t) ((:generic-type *dialect*) t)
    :else (or (get (:types *dialect*) t) (identifier t))))

(defn body [forms result?]
  (require-form (seq forms) "Expected a function body" forms)
  (let [tail (last forms)]
    (str/join "\n"
      (syntax/spaced forms
        (concat (map statement (butlast forms))
                (cond
                  (and (seq? tail) (= 'do (first tail))) [(body (rest tail) result?)]
                  result? [(str "return " (expr tail) (:end *dialect*))]
                  :else [(statement tail)]))))))

(defn function [f sep result params & forms]
  (require-form (and (= :clo/type sep) (vector? params))
                "Expected defn name: type [parameters] body" f)
  (let [args (for [[x t] (typed-pairs params)]
               ((:parameter *dialect*) (identifier x) (type-name t)))]
    (str ((:signature *dialect*) (identifier f) (type-name result) (str/join ", " args))
         " " (braces (body forms (not= 'void result))))))

;;——————————————————————————————————————————————————————————————————————————————
;; Assignments and loops
;;——————————————————————————————————————————————————————————————————————————————

;; Distinguish loops before branches and implicit returns unwrap ordinary do blocks.
(defn read-do [_ items _]
  (if (and (= 'do (first items)) (some #{:while} (rest items)))
    (apply list 'clo/do-while (rest items))
    (apply list items)))

(defn read-case [language items loc]
  (if (= 'case (first items))
    (apply list items)
    (read-do language (remove #{::reader/comma} items) loc)))

(defn take-label [xs] [(first xs) (next xs)])

;; A comma after a label extends the arm. After the body it is whitespace.
;; Swift patterns can consume several forms for a single label.
(defn switch-arms [clauses take-one]
  (loop [xs (drop-while #{::reader/comma} clauses), labels [], arms []]
    (cond
      (empty? xs) arms
      (and (empty? labels) (not (next xs))) (conj arms (with-meta [nil (first xs)] (meta (first xs))))
      :else
      (let [[label tail] (take-one xs)
            group (conj (if (seq labels) labels (with-meta [] (meta (first xs)))) label)]
        (require-form (seq tail) "Expected a body after the case labels" *form*)
        (if (= ::reader/comma (first tail))
          (do (require-form (and (next tail) (not= ::reader/comma (second tail)))
                            "Expected another case label after the comma" *form*)
              (recur (next tail) group arms))
          (recur (drop-while #{::reader/comma} (next tail)) []
                 (conj arms (with-meta [group (first tail)] (meta group)))))))))

(defn post-test [marker emit]
  (fn [& forms]
    (let [[body tail] (split-with #(not= marker %) forms)]
      (require-form (and (seq body) (= 2 (count tail)) (not= marker (second tail)))
                    (str "Expected a loop body followed by " marker " and a condition") *form*)
      (emit body (second tail)))))

(defn do-while [block]
  (post-test :while (fn [forms test] (str "do " (block forms) " while (" (expr test) ");"))))

(defn assign [target value]
  (str (expr target) " = " (expr value) (:end *dialect*)))

(def statements
  {'cond (fn [& clauses] (statement (branches clauses)))
   'do (fn [& forms] (str (:scope *dialect*) (block forms)))
   'set! (fn
           ([x value] (assign x value))
           ([x step value] (assign (list 'get x step) value)))
   'set-in! (fn [x path value] (assign (list 'get-in x path) value))
   'return (fn
             ([] (str "return" (:end *dialect*)))
             ([x] (str "return " (expr x) (:end *dialect*))))
   'break (fn [] (str "break" (:end *dialect*)))
   'continue (fn [] (str "continue" (:end *dialect*)))})

;; Each target consumes one binding. Expand the rest inside its loop scope.
(defn iteration-body [tail forms]
  (require-form (seq forms) "Expected a loop body" *form*)
  (let [[op value & more] tail
        nested (fn [x] (with-meta x (meta *form*)))]
    (cond
      (empty? tail) forms
      (#{:when :while :decl} op)
      (do (require-form (next tail) (str "Expected a value after " op) *form*)
          (let [body (iteration-body more forms)]
            (case op
              :decl (cons (nested (list 'decl value)) body)
              :when [(nested (list* 'when value body))]
              :while (let [head (some (fn [[head options]] (when (= :not (:logical options)) head))
                                       (:operators *dialect*))
                           _ (require-form head "A loop guard requires logical negation" *form*)
                           test (list (symbol head) value)]
                       (cons (nested (list 'when test '(break))) body)))))
      :else [(nested (list* (first *form*) (vec tail) forms))])))

(defn counted-loop [header]
  (fn [pairs & forms]
    (require-form (and (vector? pairs) (<= 2 (count pairs))) "Expected an index and bound" pairs)
    (let [[i marker t n] pairs
          typed? (= marker :clo/type)
          bound (if typed? n marker)
          more (vec (drop (if typed? 4 2) pairs))]
      (require-form (some? bound) "Expected a loop bound" pairs)
      (str (header (identifier i) (type-name (if typed? t 'int)) (expr bound))
           " " (block (iteration-body more forms))))))
