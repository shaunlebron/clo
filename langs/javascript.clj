(ns clo.javascript
  (:require [clojure.string :as str]
            [clo.common :as common]
            [clo.compile :refer [*form* expr statement]]
            [clo.reader :as reader]
            [clo.scripts :as s]
            [clo.syntax :as syntax :refer [check]]))

;;——————————————————————————————————————————————————————————————————————————————
;; Modules and callbacks
;;——————————————————————————————————————————————————————————————————————————————

(defn import-module [items source]
  (check (string? source) "Expected a module path" *form*)
  (str "import " (if (vector? items) (str "{ " (s/names items) " }") (str "* as " (s/id items)))
       " from " (expr source) ";"))

(defn flags [allowed xs]
  (let [[mods tail] (syntax/split-modifiers xs)]
    (check (and (every? allowed mods) (= (count mods) (count (set mods))))
           "Invalid declaration modifiers" *form*)
    [(set mods) tail]))

;;——————————————————————————————————————————————————————————————————————————————
;; Objects and destructuring
;;——————————————————————————————————————————————————————————————————————————————

(defn read-vector [_ items _]
  (loop [xs (seq items), after-separator? true, out []]
    (cond
      (empty? xs) out
      (= ::reader/comma (first xs))
      (recur (next xs) true (cond-> out after-separator? (conj ::hole)))
      :else (recur (next xs) false (conj out (first xs))))))

(defn spread? [x]
  (and (seq? x) (= '... (first x))))

(defn read-symbol [_ x loc]
  (if (and (simple-symbol? x) (not= x '...) (str/starts-with? (name x) "..."))
    (with-meta (list '... (with-meta (symbol (subs (name x) 3)) loc)) loc)
    (with-meta x loc)))

(defn read-object [_ items loc]
  (loop [[x & more :as xs] items, fields []]
    (cond
      (empty? xs) {::fields fields}
      (= x '=) (reader/fail loc "Destructuring defaults are unsupported")
      (or (symbol? x) (spread? x)) (recur more (conj fields [x]))
      (empty? more) (reader/fail loc "Expected a property value")
      :else (recur (next more) (conj fields [x (first more)])))))

(defn property-key [x]
  (cond
    (vector? x) (do (check (= 1 (count x)) "Expected one computed key" *form*)
                    (str "[" (expr (first x)) "]"))
    (keyword? x) (if (re-matches #"[A-Za-z_]\w*" (name x)) (name x) (expr x))
    (or (string? x) (reader/numeric-literal? x)) (expr x)
    :else (check false "Expected a property name or computed key" *form*)))

(defn object-text [fields]
  (if (empty? fields)
    "{}"
    (str "{ " (s/comma
                (for [[x & value] fields]
                  (if value
                    (str (property-key x) ": " (expr (first value)))
                    (expr x)))) " }")))

;; Computed keys are expressions. Only the field targets are patterns.
(defn check-pattern [x]
  (cond
    (vector? x) (doseq [item x] (check-pattern item))
    (::fields x) (doseq [field (::fields x)] (check-pattern (peek field)))
    :else (check (not (or (= x '=) (and (seq? x) (#{'= 'set!} (first x)))))
                 "Destructuring defaults are unsupported" x)))

(defn binding-name [x]
  (check-pattern x)
  (if (or (vector? x) (::fields x) (spread? x)) (expr x) (s/id x)))

(defn read-regex [_ text loc]
  (let [[prefix flags] (re-find #"^\(\?([A-Za-z-]+)\)" text)
        pattern (subs text (count prefix))]
    (when (and flags (not (and (re-matches #"[ims]+" flags) (apply distinct? flags))))
      (reader/fail loc "Use each of i, m and s at most once in a leading regex modifier"))
    (when (re-find #"[\r\n\u2028\u2029]" pattern)
      (reader/fail loc "Escape line breaks in a JavaScript regex literal"))
    (when (str/starts-with? pattern "*")
      (reader/fail loc "A JavaScript regex cannot start with an unescaped *"))
    {::regex pattern ::flags flags}))

(defn regex-text [pattern flags]
  ;; Consume escaped pairs together so only bare slashes need a backslash.
  (let [body (if (empty? pattern) "(?:)"
                 (str/replace pattern #"\\.|/" #(if (= % "/") "\\/" %)))]
    (str "/" body "/" flags)))

(defn literal [x]
  (cond
    (vector? x) (str "[" (s/comma (map #(if (= ::hole %) "" (expr %)) x))
                     (when (= ::hole (peek x)) ",") "]")
    (::regex x) (regex-text (::regex x) (::flags x))
    (::fields x) (object-text (::fields x))
    (keyword? x) (pr-str (name x))
    (string? x) (pr-str x)
    :else (check false "Invalid JavaScript literal" *form*)))

(defn parameters [params]
  (check (vector? params) "Expected function parameters" *form*)
  (check (not-any? #{::hole} params) "Only array patterns can skip parameters" *form*)
  (if (syntax/decl-vec? params)
    (s/comma
      (for [{:keys [mods target init? value]} (syntax/bindings params)]
        (do (check (empty? mods) "Unexpected parameter qualifier" *form*)
            (str (binding-name target) (when init? (str " = " (expr value)))))))
    (do (check-pattern params)
        (s/comma (map expr (syntax/untyped-parameters params))))))

(defn function-text [n & items]
  (let [[mods [params & forms]] (flags #{:export :async :generator} items)]
    (str (when (:export mods) "export ") (when (:async mods) "async ")
         "function" (when (:generator mods) "*") " " (s/id n) "(" (parameters params) ") "
         (if (seq forms) (common/braces (s/function-body forms)) "{}"))))

(defn arrow [& items]
  (let [[mods [params & forms]] (flags #{:async} items)]
    (str (when (:async mods) "async ") "(" (parameters params) ") => "
         (common/braces (s/function-body forms)))))

;;——————————————————————————————————————————————————————————————————————————————
;; Browser interop
;;——————————————————————————————————————————————————————————————————————————————

(defn variable [x]
  (check (simple-symbol? x) "Expected a JavaScript name" x)
  (str/join "?."
    (for [part (str/split (name x) #"\?\." -1)]
      (str/join "." (map #(s/id (with-meta (symbol %) (meta x)))
                         (str/split part #"\." -1))))))

;; One path keeps native short-circuiting and method receivers intact.
(defn path [root steps invoke?]
  (check (and (vector? steps) (seq steps)) "Expected a nonempty path" *form*)
  (loop [text (s/receiver root), [step & more :as xs] (seq steps), optional? false]
    (cond
      (empty? xs) text
      (= '? step)
      (do (check (and (not optional?) (or (seq more) invoke?)) "Misplaced optional marker" *form*)
          (recur (str text "?.") more true))
      (and (symbol? step) (str/starts-with? (str step) "?."))
      (do (check (not optional?) "Repeated optional marker" *form*)
          (recur (str text "?." (variable (with-meta (symbol (subs (str step) 2)) (meta step)))) more false))
      (and (symbol? step) (str/starts-with? (str step) "."))
      (recur (str text (when-not optional? ".") (variable (with-meta (symbol (subs (str step) 1)) (meta step)))) more false)
      :else (recur (str text "[" (expr step) "]") more false))))

(defn assignment-target [x]
  (check (or (symbol? x) (and (seq? x) (#{'get 'get-in} (first x))))
         "Expected an assignment target" *form*)
  (let [code (expr x)]
    ;; Inspect only the access spine: optional chains inside keys are valid.
    (letfn [(optional? [target]
              (cond
                (symbol? target) (str/includes? (str target) "?.")
                (and (seq? target) (#{'get 'get-in 'call 'call-in} (first target)))
                (let [[op root steps] target
                      steps (if (#{'get 'call} op) [steps] steps)]
                  (or (optional? root)
                      (some #(and (symbol? %)
                                  (or (= '? %)
                                      (and (re-find #"^\??\." (str %))
                                           (str/includes? (str %) "?.")))) steps)))))]
      (check (not (optional? x)) "Optional chains cannot be assignment targets" *form*))
    code))

(defn assignment [target & args]
  (if (or (vector? target) (::fields target))
    (do (check (= 1 (count args)) "Expected one assignment value" *form*)
        (str (binding-name target) " = " (expr (first args))))
    (case (count args)
      1 (str (assignment-target target) " = " (expr (first args)))
      2 (assignment (list 'get target (first args)) (second args))
      (check false "Expected an assignment value" *form*))))

(def expressions
  (merge s/expressions
    (select-keys common/expressions '[if])
    {'fn arrow
     '... #(str "..." (expr %))
     'get #(path %1 [%2] false)
     'get-in #(path %1 %2 false)
     'call (fn [x step & args] (str (path x [step] true) (s/args args)))
     'call-in (fn [x steps & args] (str (path x steps true) (s/args args)))
     'set! (fn [& args] (str "(" (apply assignment args) ")"))
     'new (fn [x & args] (str "new " (s/path x) (s/args args)))
     'await #(str "(await " (expr %) ")")
     'str (fn [& xs] (str "(\"\".concat" (s/args xs) ")"))}))

;;——————————————————————————————————————————————————————————————————————————————
;; Loops and statements
;;——————————————————————————————————————————————————————————————————————————————

(defn counted [x bound text]
  (let [i (s/id x)]
    (str "for (let " i " = 0; " i " < " bound "; " i "++) " (common/braces text))))

(defn try-block [& xs]
  (let [[main handler cleanup] (s/clauses xs)]
    (str "try " (common/block main)
         (when handler
           (str " catch (" (binding-name (first handler)) ") " (common/block (rest handler))))
         (when cleanup (str " finally " (common/block cleanup))))))

(defn conditional [test yes no]
  (str "if (" (expr test) ") " (common/braces (s/branch yes))
       " else " (common/braces (s/branch no))))

(merge s/script
  {:id :js
   :end ";"
   :identifier variable
   :call (fn [op args]
           (str (if (symbol? op) (variable op) (str "(" (expr op) ")")) (s/args args)))
   :operator-statement common/operator-statement
   :binding binding-name
   :declaration
   (fn [scope {:keys [mods target type init? value]}]
     (check (nil? type) "Unexpected type in declaration" *form*)
     (let [export? (= :export (first mods))
           [kind & more] (if export? (rest mods) mods)]
       (check (and (or (not export?) (= :module scope)) (empty? more)
                   (#{:const :let :var} kind) (or init? (and (not= kind :const) (simple-symbol? target))))
              "Expected a JavaScript declaration with a valid scope and initializer" *form*)
       (str (when export? "export ") (name kind) " " (binding-name target)
            (when init? (str " = " (expr value))) ";")))
   :readers {"#\"" read-regex "(" common/read-do "{" read-object
             "[" read-vector :symbol read-symbol :group-commas {"[" ::reader/comma}}
   :literal literal
   :expressions expressions
   :module {'import import-module 'defn function-text}
   :statements
   (merge s/statements
     {'set-in! #(str (assignment (list 'get-in %1 %2) %3) ";")
      'set! (fn [target & args]
              (let [code (apply assignment target args)]
                (str (if (::fields target) (str "(" code ")") code) ";")))
      'defn function-text
      'if conditional
      'when (fn [test & xs] (str "if (" (expr test) ") " (common/block xs)))
      'clo/do-while (common/do-while common/block)
      'while (fn [test & xs] (str "while (" (expr test) ") " (common/block xs)))
      'try try-block
      'yield #(str "yield " (expr %) ";")
      'throw #(str "throw " (expr %) ";")
      'continue (fn [] "continue;")
      'dotimes (s/iteration counted)
      'doseq (s/iteration #(str "for (const " (binding-name %1) " of " %2 ") " (common/braces %3)))})})
