(ns clothe.c-types
  (:require [clothe.compile :refer [*dialect* expr]]
            [clothe.common :as common]
            [clothe.reader :as reader]
            [clothe.syntax :as syntax :refer [check check-fresh identifier]]
            [clojure.string :as str]))

;;——————————————————————————————————————————————————————————————————————————————
;; Type expressions
;;——————————————————————————————————————————————————————————————————————————————

(defn tag [x] (:tag (meta x)))

(defn struct-type [t]
  (when (and (seq? t) (= 'struct (first t)) (= 2 (count t)) (simple-symbol? (second t)))
    {:struct (second t)}))

(defn host-name? [t]
  (and (simple-symbol? t) (not (#{'void 'bool 'int 'unsigned 'float 'double} t))))

(defn typedef-name [t]
  (when (and (seq? t) (= 'typedef (first t)) (= 2 (count t)) (host-name? (second t)))
    (second t)))

(defn pointer-op? [op]
  (and (simple-symbol? op) (re-matches #"\*+" (name op))))

(defn type-handler [kind]
  (get-in *dialect* [:type-handlers kind]))

(defn pointer-form? [t]
  (and (seq? t) (= 2 (count t)) (pointer-op? (first t))))

(defn qualifier [form position]
  (when (seq? form)
    (when-let [handler (get-in *dialect* [:qualifiers (first form)])]
      (handler form position))))

(defn- const-form? [t]
  (and (seq? t) (= 'const (first t)) (= 2 (count t))))

;; An array qualifier belongs on its innermost element.
(defn- const-type [t]
  (if (vector? t)
    (assoc t 0 (const-type (first t)))
    (list 'const t)))

;; Expand each named type, including array elements and callback signatures.
(defn expand-type [form]
  (cond
    (::reader/prefix (meta form))
    (check false "Put the type suffix after the type name" form)

    (simple-symbol? form)
    (if-let [[_ base op] (re-matches #"((?:[A-Za-z_][\w-]*::)*[A-Za-z_][\w-]*)([^\w-]+)" (name form))]
      (do (check (or (pointer-op? (symbol op)) (get-in *dialect* [:type-ops (symbol op)]))
                 "Unsupported type suffix" form)
          (with-meta (list (symbol op) (symbol base)) (meta form)))
      form)

    (const-form? form) (const-type (expand-type (second form)))

    (and (seq? form) (= '> (first form)))
    (let [[_ base & steps] form]
      (check (seq steps) "Expected (> base type-step ...)" form)
      (reduce (fn [t step]
                (with-meta
                  (cond
                    (= 'const step) (const-type t)
                    (or (pointer-op? step) (= 'struct step)
                        (get-in *dialect* [:type-ops step]) (get-in *dialect* [:qualifiers step])) (list step t)
                    (and (vector? step) (seq step)) (into [t] step)
                    :else (check false "Expected a unary type constructor or dimensions" form))
                  (meta form)))
              (expand-type base) steps))
    (seq? form) (with-meta (apply list (map expand-type form)) (meta form))
    (vector? form) (with-meta (mapv expand-type form) (meta form))
    :else form))

(defn scoped-name [x]
  (when (and (simple-symbol? x) (str/includes? (name x) "::"))
    (when-let [emit (:scoped-name *dialect*)] (emit x))))

;; Resolve built-in constructors before the language's general type syntax.
(defn extended-type [t]
  (cond
    (common/generic? t)
    (when-let [emit (:generic-type *dialect*)] {:spelling (emit t)})

    (symbol? t)
    (when-let [text (scoped-name t)] {:spelling text})

    (and (seq? t) (symbol? (first t)))
    (let [op (first t)]
      (when-not (or (pointer-op? op) (#{'const 'struct 'typedef 'fn} op)
                    (get-in *dialect* [:type-ops op]) (get-in *dialect* [:qualifiers op]))
        (when-let [handler (or (get-in *dialect* [:type-forms op]) (:type-application *dialect*))]
          {:spelling (handler t)})))))

(declare binding-type)

(defn type-symbol [t]
  (if (symbol? t) t (:named t)))

;; One opaque declaration prefix. Clothe still places the name and dimensions.
(defn checked-spelling [t]
  (when (string? t)
    (check (and (re-matches #"[A-Za-z_][A-Za-z_0-9 (),=.:*<>&+-]*" t)
                (= t (str/trim t)))
           "Expected a single target-specific type spelling without a name or dimensions" t)
    {:spelling t}))

(defn type-spelling [t]
  (when (string? t)
    (when-let [parse (type-handler :spelling)] (parse t))))

(defn spelled-type? [t]
  (if (:element t) (recur (:element t)) (boolean (:spelling t))))

(defn array-type [t & [static?]]
  (let [parse (type-handler :array)]
    (check parse "Array types are unavailable" t)
    (parse t static?)))

(defn array-declarator [t static?]
  (check (and (vector? t) (<= 2 (count t))
              (every? #(or (reader/positive-integer? %) (and static? (simple-symbol? %))) (rest t)))
         "Expected [element-type length ...] with positive lengths or named static constants" t)
  ;; Wrap the row from the inside out so [[float 2] 4] and [float 4 2] agree.
  (let [[element & lengths] t
        base (binding-type element static?)]
    (check (and base (not= 'void (type-symbol base)) (not (:reference base)))
           "Invalid array element" element)
    (reduce (fn [item n] {:element item :length n}) base (reverse lengths))))

;;——————————————————————————————————————————————————————————————————————————————
;; Pointers and storage
;;——————————————————————————————————————————————————————————————————————————————

(defn pointer-type [[op item]]
  (let [q (qualifier item :pointer)
        t (if q
            {:pointer (second item) :qualifier q}
            (let [base (binding-type item)]
              (check (and base (not (:reference base))) "Invalid pointer target" item)
              {:pointer base}))]
    (reduce (fn [inner _] {:pointer inner}) t (rest (name op)))))

(defn immutable [t]
  (if (:element t)
    (update t :element immutable)
    (assoc (if (symbol? t) {:named t} t) :const true)))

;; All type positions share these constructors. Context checks use the parsed type.
(defn binding-type
  ([t] (binding-type t false))
  ([t static?]
   (or (type-spelling t)
       (when (simple-symbol? t) t)
       (when (vector? t) (array-type t static?))
       (when-let [parse (type-handler :struct)] (parse t))
       (when (seq? t)
         (when-let [parse (get-in *dialect* [:type-ops (first t)])] (parse t)))
       (extended-type t)
       (when (pointer-form? t)
         (let [parse (type-handler :pointer)]
           (check parse "Pointer types are unavailable" t)
           (or (when-let [callback (type-handler :callback)] (callback t))
               (parse t))))
       (when (const-form? t)
         (when-let [base (binding-type (second t) static?)]
           (check (not (:reference base)) "Cannot qualify a reference" t)
           (immutable base))))))

(defn parse-type [raw]
  (binding-type (expand-type raw)))

(defn storage-type [x t]
  (if-let [q (qualifier t :storage)]
    (do (check (simple-symbol? x) "Expected a storage name" x)
        [(vary-meta x assoc :qualifier q) (second t)])
    [x t]))

(defn native-specifier? [x]
  (or (string? x) (and (seq? x) (#{'__attribute__ '__declspec} (first x)))))

;;——————————————————————————————————————————————————————————————————————————————
;; Bindings and literal types
;;——————————————————————————————————————————————————————————————————————————————

;; Only direct literals supply a declaration type. Leave wider, platform-dependent
;; integer choices to an explicit annotation.
(defn literal-type [x]
  (cond
    (common/boolean-symbols x) 'bool
    (reader/numeric-literal? x)
    (let [{:keys [suffix magnitude]} x]
      (if magnitude
        (case suffix
          nil (when (<= magnitude 2147483647) 'int)
          "u" (when (<= magnitude 4294967295) (:unsigned-type *dialect*))
          "l" (when (<= magnitude 2147483647) 'long)
          ("ul" "lu") (when (<= magnitude 4294967295) "unsigned long")
          "ll" (when (<= magnitude Long/MAX_VALUE) "long long")
          ("ull" "llu") "unsigned long long")
        (case suffix
          "f" 'float
          "l" "long double"
          "" (:float-type *dialect*))))))

(defn take-binding [args form]
  (let [[x sep t init & more] args]
    (if (= sep :clothe/type)
      (do (check (seq (drop 3 args)) "Expected name: type value" form)
          [x t init more])
      (let [type (if (and (= 'dotimes (first form)) (or (symbol? sep) (seq? sep)))
                   'int
                   (literal-type sep))]
        (check type "Expected name: type value or name literal" (if (symbol? x) x form))
        [x type sep (nnext args)]))))

(defn single-binding [items form]
  (let [[x spec value more] (take-binding items form)
        [x t] (storage-type x (expand-type spec))
        type (binding-type t)]
    (check (empty? more) "Expected one binding" form)
    (check (and (simple-symbol? x) (not (tag x)) type) "Expected a binding name and type" form)
    [(vary-meta x assoc :tag type) value]))

(defn value-name? [t]
  (and (simple-symbol? t) (not= 'void t)))

;; Only a parameter vector after the result type and modifiers marks a
;; prototype. Array types and vector initializers stay in storage declarations.
(defn declaration-form [form]
  (if (and (seq? form) (#{'defn 'decl 'typedef} (first form))
           (simple-symbol? (second form))
           (= :clothe/type (nth form 2 nil)))
    (let [[op id marker t & more] form
          [specs args] (syntax/split-modifiers more (:specifier? *dialect*))
          head (if (= op 'decl) ::prototype op)]
      (if (or (not= op 'decl) (vector? (first args)))
        (with-meta (list* head id marker t args) (assoc (meta form) :specifiers specs))
        form))
    form))

(defn attribute-item [x]
  (if (seq? x)
    (str (identifier (first x)) "(" (str/join ", " (map expr (rest x))) ")")
    (identifier x)))

(defn native-attribute [[op & items :as attr]]
  (check (seq items) "Expected a native attribute" attr)
  (case op
    __attribute__ (str "__attribute__((" (str/join ", " (map attribute-item items)) ")) ")
    __declspec (str "__declspec(" (str/join " " (map attribute-item items)) ") ")))

(defn specifiers [form]
  (apply str (for [x (:specifiers (meta form))]
               (cond
                 (seq? x) (native-attribute x)
                 (keyword? x) (str (name x) " ")
                 :else (str (pr-str x) " ")))))

;;——————————————————————————————————————————————————————————————————————————————
;; Function signatures
;;——————————————————————————————————————————————————————————————————————————————

;; A callback signature has unnamed parameter types. The pointer stars
;; surround the declared name, separate from any stars in the return type.
(defn result-type [t]
  (let [result (binding-type t)]
    (when-not (:element result) result)))

(defn callback-declarator [[op spec]]
  (when (and (seq? spec) (= 'fn (first spec)))
    (let [[_ marker result params & extra] spec]
      (check (and (= marker :clothe/type) (vector? params) (empty? extra))
             "Expected (fn: result [parameter-types]) with [] for no arguments" spec)
      (let [ret (result-type result)
            args (mapv binding-type params)]
        (check (and ret (every? #(and % (not= 'void (type-symbol %))) args))
               "Invalid callback type" spec)
        {:callback (name op) :result ret :params args}))))

(defn typed-names [args & [static?]]
  (mapv (fn [[x t]]
          (check (not (tag x)) "Expected name: type" x)
          (let [[x t] (storage-type x (expand-type t))
                type (binding-type t static?)]
            (check type "Invalid parameter or field type" t)
            (vary-meta x assoc :tag type)))
        (common/typed-pairs args)))

(defn callable-signature [f raw params]
  (let [result (result-type (expand-type raw))]
    (check (and result (not (tag f))) "Invalid return type" f)
    [(vary-meta f assoc :tag result)
     (typed-names params)]))

(defn signature [native? env f result params form]
  (let [[f params] (callable-signature f result params)
        valid? #(or (value-name? (type-symbol %)) (spelled-type? %)
                    (and native? (or (:struct %) (:pointer %) (:reference %) (:callback %))))
        ids (map identifier params)]
    (check (or (valid? (tag f)) (= 'void (tag f))) "Invalid return type" f)
    (doseq [p params]
      (check (or (valid? (tag p))
                 (and native? (:element (tag p))))
             "Invalid parameter type or missing array length" p)
      (check-fresh env p))
    (check (= (count ids) (count (set ids))) "Duplicate parameter" form)
    [f params]))

;;——————————————————————————————————————————————————————————————————————————————
;; Declarations
;;——————————————————————————————————————————————————————————————————————————————

(declare type-name)

(defn- const-suffix [t id]
  (when (:const t) (if (seq id) "const " "const")))

;; Build the declarator around its name. An empty name gives a standalone type.
(defn declarator [t id]
  (cond
    (:element t)
    (let [n (:length t)]
      (recur (:element t) (str id "[" (if (symbol? n) (identifier n) (:text n)) "]")))

    (:callback t)
    (recur (:result t)
           (str "(" (:callback t) (const-suffix t id) id ")("
                (if (empty? (:params t)) "void" (str/join ", " (map type-name (:params t)))) ")"))

    (or (:pointer t) (:reference t))
    (let [base (or (:pointer t) (:reference t))
          inner (str (when-let [q (:qualifier t)] (str q " "))
                     (if (:reference t) "&" "*")
                     (const-suffix t id) id)]
      (recur base (if (:element base) (str "(" inner ")") inner)))

    :else
    (let [base (or (:named t) t)]
      (str (when (:const t) "const ")
           (cond
             (:spelling t) (:spelling t)
             (:struct t) (str "struct " (identifier (:struct t)))
             :else (or (scoped-name base) (identifier base)))
           (when (seq id) (str " " id))))))

(defn type-name [t] (declarator t ""))

(defn attributes [x]
  (when-let [names (:attributes (meta x))]
    (check (:native? *dialect*) "Attributes require native declarations" x)
    (str "__attribute__((" (str/join ", " (map identifier names)) ")) ")))

(defn declaration [x]
  (str (attributes x)
       (when-let [q (:qualifier (meta x))] (str q " "))
       (declarator (tag x) (identifier x))
       (when-let [suffix (:binding-suffix *dialect*)] (suffix x))))

(defn prototype [name params]
  (let [args (if (and (:native? *dialect*) (empty? params)) "void" (str/join ", " (map declaration params)))]
    (str (attributes name) (declarator (tag name) (str (identifier name) "(" args ")")))))

;;——————————————————————————————————————————————————————————————————————————————
;; Type handlers
;;——————————————————————————————————————————————————————————————————————————————

(def value-types {:array array-declarator :spelling checked-spelling})
(def pointer-types {:pointer pointer-type :callback callback-declarator})
