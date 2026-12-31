(ns clo.operators
  "Native callable operators declared as data in language guides."
  (:require [clojure.edn :as edn]
            [clo.spec :as spec]))

(defn check [ok message form]
  (when-not ok (throw (ex-info message {:form form}))))

(defn validate [table]
  (check (map? table) "Expected an operator map" table)
  (doseq [[head {:keys [token prefix postfix infix statement associativity grouping signed-operands condition logical] :as options}] table]
    (check (and (string? head) (re-matches #"\S+" head)) "Expected a callable operator spelling" head)
    (check (and (map? options)
                (every? #{:token :prefix :postfix :infix :statement :associativity :grouping :signed-operands :condition :logical} (keys options)))
           "Unknown operator options" options)
    (check (or prefix postfix infix) "Expected a prefix, postfix or infix operator" options)
    (check (or (nil? prefix) (true? prefix)) "Prefix operators take one operand" options)
    (check (or (nil? postfix) (and (true? postfix) (not prefix) (not infix)))
           "Postfix operators take one operand and have a separate callable head" options)
    (check (or (nil? statement) (true? statement) (= :only statement))
           "Expected statement support as true or :only" options)
    (check (or (nil? infix) (= :chain infix) (and (integer? infix) (<= 2 infix)))
           "Expected an infix arity of at least two or :chain" options)
    (check (if (= :chain infix) (#{:left :right :comparison} associativity) (nil? associativity))
           "Associativity requires a chain operator" options)
    (check (or (nil? grouping) (and (= :chain infix) (= :left grouping) (= :left associativity)))
           "Left grouping requires a left-associative chain" options)
    (check (or (nil? signed-operands) (and (true? signed-operands) infix))
           "Signed operand grouping requires an infix operator" options)
    (check (or (nil? condition) (and (true? condition) infix))
           "Condition grouping requires an infix operator" options)
    (check (or (nil? logical) (and (= :not logical) prefix)
               (and (#{:and :or} logical) infix))
           "Logical roles require matching prefix or infix operators" options)
    (when token (check (string? token) "Expected a literal operator token" token))
    (when prefix
      (check (re-matches #"(?:[!#%&*+./:<=>?@^|~-]+|[A-Za-z_]\w*)" (or token head))
             "Expected a single prefix operator token" (or token head)))
    (when postfix
      (check (re-matches #"[!%&*+./:<=>?@^|~-]+" (or token head))
             "Expected a punctuation postfix operator token" (or token head)))
    (check (re-matches #"(?:[!#%&*+./:<=>?@^|~-]+|!?[A-Za-z_]\w*(?: [A-Za-z_]\w*)*)" (or token head))
           "Expected a native operator token" (or token head)))
  (let [uses (for [[head options] table
                   position [:prefix :postfix :infix]
                   :when (get options position)]
               [(:token options head) position])]
    (check (= (count uses) (count (set uses)))
           "Declare each native token once per position; use subs for aliases" table))
  table)

(defn read-table [file]
  (let [blocks (filter #(= "operators" (:role %)) (spec/blocks file))]
    (check (<= (count blocks) 1) (str file " Expected one operator block") nil)
    (when-let [{:keys [line text]} (first blocks)]
      (try
        (let [input (java.io.PushbackReader. (java.io.StringReader. text))
              table (edn/read {:eof ::end} input)]
          (check (= ::end (edn/read {:eof ::end} input)) "Expected one operator map" table)
          (validate table))
        (catch Exception e
          (throw (ex-info (str file ":" line " " (ex-message e)) (ex-data e) e)))))))

(defn fixity [{:keys [prefix postfix infix]} n]
  (cond
    (and prefix (= 1 n)) :prefix
    (and postfix (= 1 n)) :postfix
    (and infix (if (= :chain infix) (<= 2 n) (= infix n))) :infix))

(defn without-operators [handlers]
  (into {} (remove (fn [[_ handler]] (:clo/operator (meta handler))) handlers)))

(defn install
  ([language table] (install language table (constantly nil)))
  ([language table current-form]
   (if (nil? table)
     language
     (let [expressions (without-operators (:expressions language))
           statements (without-operators (:statements language))
           emitters {:prefix (expressions 'clo/prefix)
                     :postfix (expressions 'clo/postfix)
                     :infix (expressions 'clo/infix)}
           emit-statement (:operator-statement language)]
       (reduce
         (fn [result [spelling {:keys [token statement] :as options}]]
           (let [head (symbol spelling)
                 emit (fn [statement? args]
                        (let [position (fixity options (count args))]
                          (check position (str "Invalid operator " head " with " (count args) " operands")
                                 (or (current-form) (apply list head args)))
                          (if statement?
                            (emit-statement position (or token spelling) args)
                            (apply (emitters position) (or token spelling) args))))
                 handler #(with-meta % {:clo/operator options})]
             (check (not (or (contains? expressions head) (contains? statements head)))
                    "Operator conflicts with a grammar handler" head)
             (doseq [position [:prefix :postfix :infix] :when (get options position)]
               (check (emitters position) "Operator declarations require matching expression emitters" head))
             (when statement
               (check emit-statement "Operator declarations require a statement emitter" head))
             (cond-> result
               (not= :only statement) (assoc-in [:expressions head] (handler (fn [& args] (emit false args))))
               statement (assoc-in [:statements head] (handler (fn [& args] (emit true args)))))))
         (assoc language :operators table :expressions expressions :statements statements)
         table)))))
