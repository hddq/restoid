package main

import (
	"bufio"
	"errors"
	"flag"
	"fmt"
	"io"
	"net"
	"os"
	"slices"
	"strings"
	"sync"
	"time"

	"golang.org/x/crypto/ssh"
	"golang.org/x/crypto/ssh/knownhosts"
)

const (
	defaultPort    = "22"
	defaultTimeout = 15 * time.Second
)

var errProbeCaptured = errors.New("probe host key captured")

type config struct {
	probe          bool
	host           string
	port           string
	user           string
	knownHostsPath string
	identityPath   string
	password       string
	passphrase     string
	timeout        time.Duration
}

func main() {
	if err := run(os.Args[1:], os.Stdin, os.Stdout, os.Stderr); err != nil {
		fmt.Fprintf(os.Stderr, "restoid-ssh: %v\n", err)
		os.Exit(1)
	}
}

func run(args []string, stdin io.Reader, stdout, stderr io.Writer) error {
	cfg, err := parseConfig(args)
	if err != nil {
		return err
	}

	if cfg.probe {
		line, err := probeHostKey(cfg)
		if err != nil {
			return err
		}
		if cfg.knownHostsPath != "" {
			return os.WriteFile(cfg.knownHostsPath, []byte(line+"\n"), 0o600)
		}
		_, err = fmt.Fprintln(stdout, line)
		return err
	}

	return runSftpSubsystem(cfg, stdin, stdout, stderr)
}

func parseConfig(args []string) (config, error) {
	fs := flag.NewFlagSet("restoid-ssh", flag.ContinueOnError)
	fs.SetOutput(io.Discard)

	var (
		probe          = fs.Bool("probe", false, "probe server host key and write known_hosts entry")
		host           = fs.String("host", os.Getenv("RESTOID_SSH_HOST"), "SSH host")
		port           = fs.String("port", envOrDefault("RESTOID_SSH_PORT", defaultPort), "SSH port")
		user           = fs.String("user", os.Getenv("RESTOID_SSH_USER"), "SSH username")
		knownHostsPath = fs.String("known-hosts", os.Getenv("RESTOID_SSH_KNOWN_HOSTS"), "known_hosts file path")
		identityPath   = fs.String("identity", os.Getenv("RESTOID_SSH_IDENTITY_FILE"), "private key file path")
		timeoutStr     = fs.String("timeout", envOrDefault("RESTOID_SSH_TIMEOUT", defaultTimeout.String()), "connect timeout")
	)

	if err := fs.Parse(args); err != nil {
		return config{}, err
	}

	normalizedHost := strings.TrimSpace(*host)
	normalizedHost = strings.TrimPrefix(normalizedHost, "[")
	normalizedHost = strings.TrimSuffix(normalizedHost, "]")
	if normalizedHost == "" {
		return config{}, errors.New("missing SSH host")
	}

	normalizedPort := strings.TrimSpace(*port)
	if normalizedPort == "" {
		normalizedPort = defaultPort
	}

	timeout, err := time.ParseDuration(strings.TrimSpace(*timeoutStr))
	if err != nil || timeout <= 0 {
		timeout = defaultTimeout
	}

	password := os.Getenv("RESTOID_SSH_PASSWORD")
	if password == "" {
		password = os.Getenv("SSHPASS")
	}

	cfg := config{
		probe:          *probe,
		host:           normalizedHost,
		port:           normalizedPort,
		user:           strings.TrimSpace(*user),
		knownHostsPath: strings.TrimSpace(*knownHostsPath),
		identityPath:   strings.TrimSpace(*identityPath),
		password:       password,
		passphrase:     os.Getenv("RESTOID_SSH_KEY_PASSPHRASE"),
		timeout:        timeout,
	}

	if !cfg.probe && cfg.user == "" {
		return config{}, errors.New("missing SSH username")
	}

	return cfg, nil
}

func envOrDefault(key, fallback string) string {
	if v := strings.TrimSpace(os.Getenv(key)); v != "" {
		return v
	}
	return fallback
}

func dialSSH(addr string, clientCfg *ssh.ClientConfig) (*ssh.Client, error) {
	dialer := &net.Dialer{
		Timeout:   clientCfg.Timeout,
		KeepAlive: 30 * time.Second,
	}
	conn, err := dialer.Dial("tcp", addr)
	if err != nil {
		return nil, err
	}

	if clientCfg.Timeout > 0 {
		_ = conn.SetDeadline(time.Now().Add(clientCfg.Timeout))
	}
	sshConn, chans, reqs, err := ssh.NewClientConn(conn, addr, clientCfg)
	if err != nil {
		_ = conn.Close()
		return nil, err
	}
	_ = conn.SetDeadline(time.Time{})

	return ssh.NewClient(sshConn, chans, reqs), nil
}

func probeHostKey(cfg config) (string, error) {
	addr := net.JoinHostPort(cfg.host, cfg.port)
	var capturedKey ssh.PublicKey

	clientCfg := &ssh.ClientConfig{
		User:    cfg.user,
		Timeout: cfg.timeout,
		HostKeyCallback: func(_ string, _ net.Addr, key ssh.PublicKey) error {
			capturedKey = key
			return errProbeCaptured
		},
	}

	client, err := dialSSH(addr, clientCfg)
	if client != nil {
		_ = client.Close()
	}
	if capturedKey != nil {
		return knownhosts.Line([]string{knownhosts.Normalize(addr)}, capturedKey), nil
	}
	if err != nil {
		return "", fmt.Errorf("failed to probe host key from %s: %w", addr, err)
	}
	return "", fmt.Errorf("server %s did not present a host key", addr)
}

func runSftpSubsystem(cfg config, stdin io.Reader, stdout, stderr io.Writer) error {
	if cfg.knownHostsPath == "" {
		return errors.New("missing known_hosts file path")
	}

	hostKeyCallback, err := knownhosts.New(cfg.knownHostsPath)
	if err != nil {
		return fmt.Errorf("failed to load known_hosts: %w", err)
	}

	authMethods, err := buildAuthMethods(cfg)
	if err != nil {
		return err
	}

	addr := net.JoinHostPort(cfg.host, cfg.port)
	clientCfg := &ssh.ClientConfig{
		User:              cfg.user,
		Auth:              authMethods,
		HostKeyCallback:   hostKeyCallback,
		HostKeyAlgorithms: preferredHostKeyAlgorithms(cfg.knownHostsPath, addr),
		Timeout:           cfg.timeout,
	}

	client, err := dialSSH(addr, clientCfg)
	if err != nil {
		return fmt.Errorf("ssh connection to %s failed: %w", addr, err)
	}
	defer client.Close()

	session, err := client.NewSession()
	if err != nil {
		return fmt.Errorf("failed to open ssh session: %w", err)
	}
	defer session.Close()

	stdinPipe, err := session.StdinPipe()
	if err != nil {
		return fmt.Errorf("failed to open ssh stdin pipe: %w", err)
	}
	stdoutPipe, err := session.StdoutPipe()
	if err != nil {
		return fmt.Errorf("failed to open ssh stdout pipe: %w", err)
	}
	stderrPipe, err := session.StderrPipe()
	if err != nil {
		return fmt.Errorf("failed to open ssh stderr pipe: %w", err)
	}

	if err := session.RequestSubsystem("sftp"); err != nil {
		return fmt.Errorf("failed to start sftp subsystem: %w", err)
	}

	go func() {
		_, _ = io.Copy(stdinPipe, stdin)
		_ = stdinPipe.Close()
	}()

	var wg sync.WaitGroup
	wg.Add(2)
	go func() {
		defer wg.Done()
		_, _ = io.Copy(stdout, stdoutPipe)
	}()
	go func() {
		defer wg.Done()
		_, _ = io.Copy(stderr, stderrPipe)
	}()

	wg.Wait()
	return nil
}

func buildAuthMethods(cfg config) ([]ssh.AuthMethod, error) {
	if cfg.identityPath != "" {
		keyData, err := os.ReadFile(cfg.identityPath)
		if err != nil {
			return nil, fmt.Errorf("failed to read private key: %w", err)
		}

		var signer ssh.Signer
		if cfg.passphrase != "" {
			signer, err = ssh.ParsePrivateKeyWithPassphrase(keyData, []byte(cfg.passphrase))
		} else {
			signer, err = ssh.ParsePrivateKey(keyData)
		}
		if err != nil {
			return nil, fmt.Errorf("failed to parse private key: %w", err)
		}
		return []ssh.AuthMethod{ssh.PublicKeys(signer)}, nil
	}

	if cfg.password == "" {
		return nil, errors.New("missing SSH password or private key")
	}

	password := cfg.password
	return []ssh.AuthMethod{
		ssh.Password(password),
		ssh.KeyboardInteractive(func(_, _ string, questions []string, _ []bool) ([]string, error) {
			answers := make([]string, len(questions))
			for i := range questions {
				answers[i] = password
			}
			return answers, nil
		}),
	}, nil
}

// preferredHostKeyAlgorithms returns host key types already recorded in known_hosts
// for addr so servers with multiple host keys offer the trusted algorithm first.
func preferredHostKeyAlgorithms(knownHostsPath, addr string) []string {
	f, err := os.Open(knownHostsPath)
	if err != nil {
		return nil
	}
	defer f.Close()

	normalized := knownhosts.Normalize(addr)
	var algos []string
	scanner := bufio.NewScanner(f)
	for scanner.Scan() {
		line := strings.TrimSpace(scanner.Text())
		if line == "" || strings.HasPrefix(line, "#") {
			continue
		}
		_, hosts, pubKey, _, _, err := ssh.ParseKnownHosts([]byte(line))
		if err != nil || pubKey == nil {
			continue
		}
		if slices.Contains(hosts, normalized) {
			algo := pubKey.Type()
			if algo == ssh.KeyAlgoRSA {
				// Prefer SHA-2 RSA signatures over legacy ssh-rsa while remaining compatible.
				for _, rsaAlgo := range []string{ssh.KeyAlgoRSASHA512, ssh.KeyAlgoRSASHA256, ssh.KeyAlgoRSA} {
					if !slices.Contains(algos, rsaAlgo) {
						algos = append(algos, rsaAlgo)
					}
				}
			} else if !slices.Contains(algos, algo) {
				algos = append(algos, algo)
			}
		}
	}
	return algos
}
