(ns clo.substitutions
  "Inline substitution tables for #clo modules."
  (:require [clo.reader :as reader]
            [clojure.edn :as edn]
            [clojure.string :as str]
            [clojure.walk :as walk]))

(defn check [ok message form]
  (when-not ok (throw (ex-info message {:form form}))))

(def omitted (Object.))

(defn blank [s]
  (str/replace s #"[^\r\n]" " "))

;; Keep the settings in EDN, including when :langs follows :subs. Skip
;; the contents of the substitution map until we know the column dialects.
(defn substitution-span [text]
  (let [tokens (re-matcher #";[^\r\n]*|\"(?:\\.|[^\"\\])*\"|[{}]|[^\s,;\"{}\[\]()]+|[\[\]()]" text)]
    (loop [depth 0, subs? false, start nil]
      (when (.find tokens)
        (let [token (.group tokens)]
          (cond
            (str/starts-with? token ";") (recur depth subs? start)
            (= token "{") (recur (inc depth) false (if subs? (.start tokens) start))
            (= token "}") (cond
                            (and start (= depth 2)) [start (.end tokens)]
                            (> depth 1) (recur (dec depth) false start))
            :else (recur depth (and (= depth 1) (= token ":subs")) start)))))))

(defn header [source]
  (when-let [prefix (re-find #"\A(?:[\s,]++|;[^\r\n]*+)*+#clo(?=[\s{]|$)" source)]
    (let [text (subs source (count prefix))
          [start end] (substitution-span text)
          settings (if start (str (subs text 0 start) "{}" (subs text end)) text)
          input (java.io.PushbackReader. (java.io.StringReader. settings))
          config (try (edn/read input)
                      (catch Exception e
                        (throw (ex-info (str "Invalid #clo header: " (ex-message e)) {} e))))
          body (slurp input)]
      (check (and (map? config) (every? #{:langs :subs :globals :opts} (keys config)))
             "Expected #clo with :langs and optional :subs, :globals and :opts" config)
      (check (map? (:subs config {})) "Expected a :subs map" config)
      [(cond-> (dissoc config :subs)
         start (assoc :subs (str (blank prefix) (blank (subs text 0 start)) (subs text start end))))
       (str (blank (subs source 0 (- (count source) (count body)))) body)])))

(defn rule-name [pattern]
  (if (list? pattern) (first pattern) pattern))

(defn check-pattern [pattern]
  (cond
    (or (symbol? pattern) (qualified-keyword? pattern)) nil
    (and (list? pattern) (symbol? (first pattern)))
    (let [args (rest pattern)]
      (check (not-any? #{'...} (butlast args)) "Put ... last in a call pattern" pattern)
      (check (and (every? simple-symbol? args) (= (count args) (count (set args))))
             "Expected distinct parameter names" pattern))
    :else (check false "Expected a symbol, a qualified keyword or a call with a symbol head" pattern)))

(defn check-replacement [pattern value]
  (cond
    (keyword? pattern)
    (check (or (= omitted value) (simple-keyword? value))
           "Expected a keyword or an empty column. Use a comma to omit a modifier." pattern)

    (symbol? pattern)
    (check (not (keyword? value)) "Expected a symbol, type or value" pattern)

    :else
    (let [args (rest pattern)
          nodes (tree-seq coll? seq value)]
      (when (seq args)
        (check (and (seq? value) (symbol? (first value))
                    (= args (filter (set args) nodes)))
               "Expected a call using each parameter once in order" value))
      (when (some #{'...} nodes)
        (check (and (= '... (last args))
                    (some #(and (seq? %) (some #{'...} (rest %))) nodes))
               "Use ... as a call argument with a matching ... in the pattern" value)))))

(defn replacement [form kind pattern [text loc :as token]]
  (when-not kind (reader/fail loc "Too many substitution columns"))
  (try
    (let [value (if (#{"," "]"} text) omitted (form kind token))]
      (check-replacement pattern value)
      value)
    (catch Exception e
      (throw (ex-info (str kind " — " (ex-message e)) (merge loc (ex-data e)) e)))))

;; Only commas between complete forms can leave a column empty.
(defn read-row [next-token form langs pattern]
  (let [[open loc] (next-token ::key)]
    (when-not (= "[" open) (reader/fail loc "Expected a substitution vector"))
    (loop [values [], vacant? true]
      (let [kind (get langs (count values))
            [text pos :as token] (next-token kind :commas)
            boundary? (#{"," "]"} text)]
        (when-not token (reader/fail loc "Unclosed substitution vector"))
        (let [row (if (or (not boundary?) (and vacant? (or (seq values) (= text ","))))
                    (conj values (replacement form kind pattern token))
                    values)]
          (if (= text "]")
            (do (when-let [missing (get langs (count row))]
                  (reader/fail pos (str "Missing substitution for " missing)))
                row)
            (recur row (= text ","))))))))

(defn arity [pattern]
  (when (list? pattern)
    (let [args (rest pattern)]
      [(if (= '... (last args)) :variadic :exact)
       (count (remove #{'...} args))])))

(defn check-overload [patterns pattern]
  (doseq [existing patterns]
    (check (and (list? existing) (list? pattern)) "Duplicate substitution name" pattern)
    (check (not= (arity existing) (arity pattern)) "Duplicate substitution arity" pattern)
    (check (not (and (= :variadic (first (arity existing)))
                     (= :variadic (first (arity pattern)))))
           "Ambiguous variadic substitution" pattern)))

(defn read-rules [next-token form langs]
  (loop [rules {}, start (second (next-token ::key))]
    (let [[token loc :as key-token] (next-token ::key)]
      (when-not token (reader/fail start "Unclosed substitution map"))
      (if (= "}" token)
        rules
        (let [pattern (try (form ::key key-token)
                           (catch Exception e
                             (throw (ex-info (str "Invalid substitution key " token " — " (ex-message e)) loc e))))
              id (rule-name pattern)
              row (try
                    (check-pattern pattern)
                    (check-overload (map first (rules id)) pattern)
                    (read-row next-token form langs pattern)
                    (catch Exception e
                      (throw (ex-info (str "Substitution " (pr-str pattern) " — " (ex-message e))
                                      (merge loc (ex-data e)) e))))]
          (recur (update rules id (fnil conj []) [pattern row]) start))))))

(defn tables [languages langs text]
  (when text
    ;; Native spellings such as ^= and @ are symbols, not EDN reader macros.
    (let [key-reader {:operators (apply merge (map :operators (vals languages)))
                      :readers {:symbol-pattern #"\^"
                                :token (fn [s _] (edn/read-string s))}}
          rules (reader/with-reader (assoc languages ::key key-reader) text nil
                  (fn [next-token form _] (read-rules next-token form langs)))]
      (into {} (for [[i lang] (map-indexed vector langs)]
                 [lang (into {} (for [[id rows] rules]
                                  [id (mapv (fn [[pattern row]] [pattern (nth row i)]) rows)]))])))))

(defn aliases [rules]
  (into {} (for [[id rows] rules
                   :let [[pattern value] (first rows)]]
             [(str id) (if (keyword? pattern) (when-not (= omitted value) value) id)])))

(defn drop-omissions [form]
  (if (and (sequential? form) (some #(= omitted %) form))
    (let [items (remove #(= omitted %) form)
          ;; Vector comma offsets count retained items, including modifiers.
          loc (if-let [commas (::reader/commas (meta form))]
                (let [offsets (vec (reductions (fn [n x] (if (= omitted x) n (inc n))) 0 form))]
                  (assoc (meta form) ::reader/commas (mapv offsets commas)))
                (meta form))]
      (with-meta (if (vector? form) (vec items) (apply list items)) loc))
    form))

(defn expand-call [pattern template form]
  (let [params (rest pattern)
        spread? (= '... (last params))
        fixed (if spread? (butlast params) params)
        args (rest form)]
    (check ((if spread? <= =) (count fixed) (count args))
           (str "Expected arguments for " pattern) form)
    (if (seq? template)
      (let [bindings (zipmap fixed args)
            tail (drop (count fixed) args)
            ;; Walk only the template. Forwarded arguments have already expanded.
            fill (fn fill [x]
                   (cond
                     (symbol? x) (get bindings x x)
                     (and spread? (seq? x))
                     (with-meta (apply list (mapcat #(if (= '... %) tail [(fill %)]) x)) (meta x))
                     :else (walk/walk fill identity x)))]
        (with-meta (fill template) (meta form)))
      template)))

(defn call-rule [rows form]
  (when (list? (ffirst rows))
    (or (some (fn [[pattern :as row]]
                (when (= [:exact (count (rest form))] (arity pattern)) row)) rows)
        (some (fn [[pattern :as row]]
                (let [[kind n] (arity pattern)]
                  (when (and (= :variadic kind) (<= n (count (rest form)))) row))) rows)
        (check false (str "Expected arguments for " (str/join " or " (map first rows))) form))))

(defn expand
  ([rules forms] (expand rules forms false))
  ([rules forms thread?] (expand rules forms thread? {}))
  ([rules forms thread? type-arguments]
    (letfn [(items [xs call?]
              ;; The reader's type marker owns exactly the following form.
              (let [positions (when call?
                                (or (type-arguments [(first xs) (count (rest xs))])
                                    (type-arguments (first xs))))]
                (loop [[x & more :as xs] (seq xs), result []]
                  (cond
                    (empty? xs) result
                    (= :clo/type x)
                    (recur (next more) (conj result x (type-form (first more))))
                    :else (recur more (conj result (if (contains? positions (dec (count result)))
                                                     (type-form x)
                                                     (rewrite x))))))))
            (rebuild [original values]
              (with-meta (if (vector? original) (vec values) (apply list values)) (meta original)))
            (type-form [x]
              (cond
                ;; Array dimensions remain value expressions.
                (vector? x) (rebuild x (cons (type-form (first x)) (map rewrite (rest x))))
                ;; Generic arguments can contain both types and constant expressions.
                (and (record? x) (contains? x :base) (contains? x :args))
                (assoc x :base (rewrite (:base x)) :args (map type-form (:args x)))
                (seq? x)
                (rebuild x (map (fn [item]
                                  (cond
                                    (and (= 'fn (first x)) (vector? item))
                                    (rebuild item (map type-form item))
                                    (and (= '> (first x)) (vector? item))
                                    (rebuild item (map rewrite item))
                                    :else (type-form item))) x))
                (symbol? x) (rewrite x)
                :else (walk/walk type-form identity x)))
            (rewrite [original]
              ;; Match the original head; replacement rows are final.
              (let [original (if (and thread? (seq? original) (= 'clo/-> (first original)))
                               (with-meta (macroexpand-1 (cons '-> (rest original))) (meta original))
                               original)
                    form (cond
                           (and (record? original) (contains? original :base) (contains? original :args))
                           (type-form original)
                           (sequential? original) (rebuild original (items original (seq? original)))
                           :else (walk/walk rewrite identity original))
                    x (drop-omissions form)]
                (when (seq? form)
                  (check (not= omitted (first form)) "Cannot omit a call head" form))
                (cond
                  (seq? x)
                  (if-let [[pattern template] (call-rule (rules (first original)) x)]
                    (expand-call pattern template x)
                    x)
                  (symbol? x)
                  (let [[pattern value] (first (rules x))]
                    (if (symbol? pattern)
                      (if (symbol? value) (with-meta value (meta x)) value)
                      x))
                  :else x)))]
      (rewrite forms))))
